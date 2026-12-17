package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.KeyShortcutBinding
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.event.PointerEvent
import kotlin.math.hypot

/**
 * Domain-agnostic keyboard shortcut and pointer drag/click/double-click/tap router for an [AbstractOverlay].
 *
 * - Disambiguates stage window-drag gestures (`>= dragSlopPx` movement on primary pointer press)
 *   from debounced single-click actions (`250ms` default) and double-click actions (defaulting to
 *   [OverlayActions.onToggleFullscreen]).
 * - On touch-primary targets (`isTouchPrimaryMode == true`), single tap toggles overlay visibility
 *   via [AutoHideController.toggleVisibilityByTap] and never triggers stage window drag; optional
 *   multi-tap edge gestures report via [onEdgeDoubleTap].
 * - Isolates interactive child controls ([isolateInteractiveComponent] / [notifyIsolatedInteraction])
 *   so button clicks, scrubbing, and embedded titlebar actions never trigger stage drag or surface clicks.
 * - Ignores keyboard shortcuts whenever a text input is focused ([isTextInputFocusedProvider]).
 */
class OverlayInputRouter(
    var autoHideController: AutoHideController? = null,
    val clickDebounceMs: Int = DEFAULT_CLICK_DEBOUNCE_MS,
    var isTouchPrimaryMode: Boolean = GenericUI.activeFactory?.backendTarget?.isTouchPrimary == true,
    var isTextInputFocusedProvider: () -> Boolean = { InputFocusManager.isTypingInTextInput },
    initialShortcuts: List<OverlayShortcutBinding> = emptyList(),
    var onSurfaceClick: (() -> Unit)? = null,
    var onSurfaceDoubleClick: (() -> Unit)? = null,
    var onEdgeDoubleTap: ((edge: HorizontalEdge, tapCount: Int) -> Unit)? = null
) : Disposable {

    var windowDragEnabledProvider: () -> Boolean = { false }
    var onWindowDragMove: (() -> Unit)? = null
    var dragSlopPx: Float = DEFAULT_DRAG_SLOP_PX
    var allowInputWhenForcedHidden: Boolean = false
    var isInteractiveDragActiveProvider: () -> Boolean = { PointerDragManager.isDragging }
    var edgeDoubleTapEnabled: Boolean = false
    var doubleTapWindowMs: Int = DEFAULT_DOUBLE_TAP_WINDOW_MS
    var edgeTapContinuationMs: Int = DEFAULT_EDGE_TAP_CONTINUATION_MS
    var edgeTapSideFraction: Float = DEFAULT_EDGE_TAP_SIDE_FRACTION
    var stageWidthProvider: () -> Float = { 0f }
    var onEdgeTapChainEnded: ((edge: HorizontalEdge, tapCount: Int) -> Unit)? = null

    private val shortcuts = mutableListOf<OverlayShortcutBinding>()
    private val registryDisposables = linkedMapOf<String, Disposable>()
    private var boundComponent: AbstractComponent? = null
    private var boundStateProvider: (() -> OverlayState)? = null
    private var boundActionsProvider: (() -> OverlayActions)? = null
    private var pendingClickTimerId: Int = -1
    private var pendingTouchSingleTapTimerId: Int = -1
    private var pendingFirstTapEdge: HorizontalEdge? = null
    private var edgeChainContinuationTimerId: Int = -1
    private var activeEdgeChainSide: HorizontalEdge? = null
    private var edgeChainTapCount: Int = 0
    private var lastStagePointerX: Float? = null
    private var suppressNextDoubleClickOnce: Boolean = false

    private var stagePressActive: Boolean = false
    private var stageDragTriggered: Boolean = false
    private var suppressClickAfterStageDrag: Boolean = false
    private var dragClickSuppressResetTimerId: Int = -1
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var downScreenX: Float = 0f
    private var downScreenY: Float = 0f
    private var hasScreenOrigin: Boolean = false

    private var isolatedInteractionActive: Boolean = false
    private var isolatedInteractionResetTimerId: Int = -1
    private var isolatedClickSuppressed: Boolean = false
    private var isolatedClickResetTimerId: Int = -1
    private var isolatedDoubleClickSuppressed: Boolean = false

    private var clickHandledInCurrentGesture: Boolean = false
    private var lastClickSource: AbstractComponent? = null
    private var doubleClickHandledInCurrentGesture: Boolean = false
    private var lastDoubleClickSource: AbstractComponent? = null

    override var isDisposed: Boolean = false
        private set

    init {
        for (binding in initialShortcuts) {
            registerShortcut(binding)
        }
    }

    val registeredShortcuts: List<OverlayShortcutBinding>
        get() = shortcuts.toList()

    fun registerShortcut(binding: OverlayShortcutBinding) {
        shortcuts.removeAll { it.id == binding.id }
        shortcuts.add(binding)
        registerBindingToBoundComponent(binding)
    }

    fun unregisterShortcut(id: String): Boolean {
        registryDisposables.remove(id)?.dispose()
        boundComponent?.peekShortcuts()?.unregister(id)
        return shortcuts.removeAll { it.id == id }
    }

    fun clearShortcuts() {
        disposeRegistryDisposables()
        shortcuts.clear()
    }

    private fun isInputBlockedByForcedHidden(): Boolean =
        autoHideController?.forcedVisibility == false && !allowInputWhenForcedHidden

    /**
     * Records a primary pointer press on the stage surface for drag-vs-click disambiguation.
     * Never initiates window drag directly on pointer down; movement must exceed [dragSlopPx].
     */
    fun handlePointerDown(event: PointerEvent = PointerEvent()) {
        if (isDisposed || event.isPropagationStopped) return
        if (isInputBlockedByForcedHidden()) {
            stagePressActive = false
            return
        }
        if (!isTouchPrimaryMode || autoHideController?.isOverlayVisible == true) {
            autoHideController?.notifyUserActivity()
        }
        if (isolatedInteractionActive || event.button > 0) {
            stagePressActive = false
            return
        }
        clearIsolatedClickResetTimer()
        isolatedClickSuppressed = false
        isolatedDoubleClickSuppressed = false
        suppressNextDoubleClickOnce = false
        clickHandledInCurrentGesture = false
        lastClickSource = null
        doubleClickHandledInCurrentGesture = false
        lastDoubleClickSource = null
        if (event.x >= 0f) {
            lastStagePointerX = event.x
        }
        if (event.clickCount >= 2 && !isTouchPrimaryMode) {
            stagePressActive = false
            stageDragTriggered = false
            suppressClickAfterStageDrag = false
            clearDragClickSuppressResetTimer()
            return
        }
        clearDragClickSuppressResetTimer()
        stagePressActive = true
        stageDragTriggered = false
        suppressClickAfterStageDrag = false
        downX = event.x
        downY = event.y
        downScreenX = event.screenX
        downScreenY = event.screenY
        hasScreenOrigin = (event.screenX != 0f || event.screenY != 0f)
    }

    /**
     * Wakes the HUD and initiates a window drag once primary press movement exceeds [dragSlopPx].
     */
    fun handlePointerMove(event: PointerEvent = PointerEvent()) {
        if (isDisposed || event.isPropagationStopped) return
        if (!isInputBlockedByForcedHidden() && (!isTouchPrimaryMode || autoHideController?.isOverlayVisible == true)) {
            autoHideController?.notifyUserActivity()
        }
        if (stagePressActive &&
            !stageDragTriggered &&
            !isTouchPrimaryMode &&
            !isolatedInteractionActive &&
            !isInputBlockedByForcedHidden() &&
            windowDragEnabledProvider() &&
            !isInteractiveDragActiveProvider()
        ) {
            val useScreen = hasScreenOrigin && (event.screenX != 0f || event.screenY != 0f)
            val dx = if (useScreen) event.screenX - downScreenX else event.x - downX
            val dy = if (useScreen) event.screenY - downScreenY else event.y - downY
            if (hypot(dx.toDouble(), dy.toDouble()) >= dragSlopPx.toDouble()) {
                stageDragTriggered = true
                stagePressActive = false
                suppressClickAfterStageDrag = true
                clearDragClickSuppressResetTimer()
                cancelPendingClickTimer()
                onWindowDragMove?.invoke()
            }
        }
    }

    /**
     * Ends the active stage press tracking and ensures a post-drag release click is suppressed.
     */
    fun handlePointerUp(event: PointerEvent = PointerEvent()) {
        if (isDisposed || event.isPropagationStopped) return
        if (event.x >= 0f) {
            lastStagePointerX = event.x
        }
        stagePressActive = false
        if (stageDragTriggered) {
            suppressClickAfterStageDrag = true
            stageDragTriggered = false
            scheduleDragClickSuppressResetTimer(0)
        }
        if (isolatedInteractionActive && !isInteractiveDragActiveProvider()) {
            endIsolatedInteraction()
        }
    }

    /**
     * Handles a primary pointer click or touch tap on the overlay background surface.
     */
    fun handlePointerClick(state: OverlayState, actions: OverlayActions) {
        handlePointerClickInternal(source = null, stateProvider = { state }, actionsProvider = { actions })
    }

    /**
     * Handles a primary pointer click or touch tap on the overlay background surface using live
     * [stateProvider] and [actionsProvider] evaluated when the debounce timer fires.
     */
    fun handlePointerClick(stateProvider: () -> OverlayState, actionsProvider: () -> OverlayActions) {
        handlePointerClickInternal(source = null, stateProvider = stateProvider, actionsProvider = actionsProvider)
    }

    fun handleStageTap(
        tapX: Float,
        stageWidth: Float,
        stateProvider: () -> OverlayState,
        actionsProvider: () -> OverlayActions
    ) {
        if (isDisposed || isInputBlockedByForcedHidden()) return
        if (!isTouchPrimaryMode) {
            handlePointerClickInternal(source = null, stateProvider = stateProvider, actionsProvider = actionsProvider)
            return
        }
        if (stageDragTriggered || suppressClickAfterStageDrag) {
            if (!stageDragTriggered) {
                suppressClickAfterStageDrag = false
                clearDragClickSuppressResetTimer()
            }
            return
        }
        if (isolatedClickSuppressed) {
            return
        }
        if (clickHandledInCurrentGesture) {
            return
        }
        handleTouchStageTapInternal(
            tapX = tapX,
            stageWidth = stageWidth,
            stateProvider = stateProvider,
            actionsProvider = actionsProvider
        )
    }

    private fun handlePointerClickInternal(
        source: AbstractComponent?,
        stateProvider: () -> OverlayState,
        actionsProvider: () -> OverlayActions
    ) {
        if (isDisposed || isInputBlockedByForcedHidden()) return
        if (stageDragTriggered || suppressClickAfterStageDrag) {
            if (!stageDragTriggered) {
                suppressClickAfterStageDrag = false
                clearDragClickSuppressResetTimer()
            }
            return
        }
        if (isolatedClickSuppressed) {
            return
        }
        if (isTouchPrimaryMode || clickDebounceMs <= 0) {
            if (clickHandledInCurrentGesture && (source == null || lastClickSource !== source)) return
            markClickHandledInCurrentGesture(source)
        }
        if (isTouchPrimaryMode) {
            val resolvedWidth = stageWidthProvider().takeIf { it > 0f }
                ?: source?.getBounds()?.width?.toFloat()?.takeIf { it > 0f }
                ?: 0f
            val resolvedTapX = lastStagePointerX ?: -1f
            handleTouchStageTapInternal(
                tapX = resolvedTapX,
                stageWidth = resolvedWidth,
                stateProvider = stateProvider,
                actionsProvider = actionsProvider
            )
            return
        }
        autoHideController?.notifyUserActivity()
        cancelPendingClickTimer()
        if (clickDebounceMs <= 0) {
            dispatchSurfaceClick(actionsProvider)
        } else {
            pendingClickTimerId = UiTimerScheduler.setTimeout(clickDebounceMs) {
                pendingClickTimerId = -1
                if (!isDisposed && !isInputBlockedByForcedHidden()) {
                    dispatchSurfaceClick(actionsProvider)
                }
            }
        }
    }

    private fun dispatchSurfaceClick(actionsProvider: () -> OverlayActions) {
        val custom = onSurfaceClick
        if (custom != null) {
            custom.invoke()
        } else {
            actionsProvider().onPrimaryAction?.invoke()
        }
    }

    private fun resolveHorizontalEdge(tapX: Float, stageWidth: Float): HorizontalEdge? {
        if (stageWidth <= 0f || tapX < 0f) return null
        val frac = (tapX / stageWidth).coerceIn(0f, 1f)
        val sideFrac = edgeTapSideFraction.coerceIn(0.1f, 0.49f)
        return when {
            frac < sideFrac -> HorizontalEdge.LEFT
            frac > (1f - sideFrac) -> HorizontalEdge.RIGHT
            else -> null
        }
    }

    private fun handleTouchStageTapInternal(
        tapX: Float,
        stageWidth: Float,
        stateProvider: () -> OverlayState,
        actionsProvider: () -> OverlayActions
    ) {
        val tappedEdge = if (edgeDoubleTapEnabled && onEdgeDoubleTap != null) {
            resolveHorizontalEdge(tapX, stageWidth)
        } else {
            null
        }
        if (tappedEdge == null) {
            cancelTouchEdgeSequence()
            autoHideController?.toggleVisibilityByTap()
            return
        }

        val currentChainEdge = activeEdgeChainSide
        if (currentChainEdge != null) {
            if (tappedEdge == currentChainEdge) {
                continueTouchEdgeChain(tappedEdge)
                return
            } else {
                endActiveEdgeChainOnly()
            }
        }

        val waitingFirstEdge = pendingFirstTapEdge
        if (waitingFirstEdge != null) {
            if (tappedEdge == waitingFirstEdge) {
                clearPendingTouchSingleTapTimer()
                pendingFirstTapEdge = null
                startTouchEdgeChain(tappedEdge)
                return
            } else {
                clearPendingTouchSingleTapTimer()
                pendingFirstTapEdge = null
            }
        }

        if (doubleTapWindowMs <= 0) {
            autoHideController?.toggleVisibilityByTap()
            return
        }
        pendingFirstTapEdge = tappedEdge
        pendingTouchSingleTapTimerId = UiTimerScheduler.setTimeout(doubleTapWindowMs) {
            pendingTouchSingleTapTimerId = -1
            pendingFirstTapEdge = null
            if (!isDisposed && !isInputBlockedByForcedHidden()) {
                autoHideController?.toggleVisibilityByTap()
            }
        }
    }

    private fun startTouchEdgeChain(edge: HorizontalEdge) {
        activeEdgeChainSide = edge
        edgeChainTapCount = 1
        onEdgeDoubleTap?.invoke(edge, edgeChainTapCount)
        scheduleEdgeChainContinuationReset()
    }

    private fun continueTouchEdgeChain(edge: HorizontalEdge) {
        edgeChainTapCount += 1
        onEdgeDoubleTap?.invoke(edge, edgeChainTapCount)
        scheduleEdgeChainContinuationReset()
    }

    private fun scheduleEdgeChainContinuationReset() {
        clearEdgeChainContinuationTimer()
        val delay = edgeTapContinuationMs.coerceAtLeast(100)
        edgeChainContinuationTimerId = UiTimerScheduler.setTimeout(delay) {
            edgeChainContinuationTimerId = -1
            endActiveEdgeChainOnly()
        }
    }

    private fun endActiveEdgeChainOnly() {
        clearEdgeChainContinuationTimer()
        val prevEdge = activeEdgeChainSide
        val prevCount = edgeChainTapCount
        activeEdgeChainSide = null
        edgeChainTapCount = 0
        if (prevEdge != null) {
            onEdgeTapChainEnded?.invoke(prevEdge, prevCount)
        }
    }

    private fun cancelTouchEdgeSequence() {
        clearPendingTouchSingleTapTimer()
        pendingFirstTapEdge = null
        endActiveEdgeChainOnly()
    }

    private fun clearPendingTouchSingleTapTimer() {
        val id = pendingTouchSingleTapTimerId
        pendingTouchSingleTapTimerId = -1
        if (id > 0) {
            UiTimerScheduler.clearTimer(id)
        }
    }

    private fun clearEdgeChainContinuationTimer() {
        val id = edgeChainContinuationTimerId
        edgeChainContinuationTimerId = -1
        if (id > 0) {
            UiTimerScheduler.clearTimer(id)
        }
    }

    /**
     * Handles a pointer double-click on the overlay surface, cancelling any pending debounced single-click
     * and invoking [onSurfaceDoubleClick] or [OverlayActions.onToggleFullscreen].
     */
    fun handlePointerDoubleClick(state: OverlayState, actions: OverlayActions) {
        handlePointerDoubleClickInternal(source = null, stateProvider = { state }, actionsProvider = { actions })
    }

    /**
     * Handles a pointer double-click on the overlay surface using live [stateProvider] and
     * [actionsProvider], cancelling any pending debounced single-click.
     */
    fun handlePointerDoubleClick(stateProvider: () -> OverlayState, actionsProvider: () -> OverlayActions) {
        handlePointerDoubleClickInternal(source = null, stateProvider = stateProvider, actionsProvider = actionsProvider)
    }

    private fun handlePointerDoubleClickInternal(
        source: AbstractComponent?,
        stateProvider: () -> OverlayState,
        actionsProvider: () -> OverlayActions
    ) {
        if (isDisposed || isInputBlockedByForcedHidden()) return
        if (isTouchPrimaryMode) {
            return
        }
        val activelyDragging = stageDragTriggered
        val suppressedByStageDrag = activelyDragging || suppressClickAfterStageDrag
        stagePressActive = false
        if (!activelyDragging) {
            stageDragTriggered = false
            suppressClickAfterStageDrag = false
            clearDragClickSuppressResetTimer()
        }
        cancelPendingClickTimer()
        if (suppressedByStageDrag) {
            return
        }
        if (suppressNextDoubleClickOnce || isolatedDoubleClickSuppressed) {
            suppressNextDoubleClickOnce = false
            isolatedDoubleClickSuppressed = false
            return
        }
        if (doubleClickHandledInCurrentGesture && (source == null || lastDoubleClickSource !== source)) return
        markDoubleClickHandledInCurrentGesture(source)
        autoHideController?.notifyUserActivity()
        val customDoubleClick = onSurfaceDoubleClick
        if (customDoubleClick != null) {
            customDoubleClick.invoke()
        } else {
            actionsProvider().onToggleFullscreen?.invoke()
        }
    }

    /**
     * Isolates an interaction handled by embedded chrome (such as [OverlayWindowTitleBar] or its
     * buttons) so stage drag tracking, pending debounced single-click toggles, and
     * bubbled click / double-click events do not fire on the underlying overlay surface.
     */
    fun notifyIsolatedInteraction(isDoubleClick: Boolean = false, wakeHud: Boolean = true) {
        if (isDisposed) return
        isolatedInteractionActive = true
        stagePressActive = false
        stageDragTriggered = false
        suppressClickAfterStageDrag = false
        cancelPendingClickTimer()
        cancelTouchEdgeSequence()
        if (wakeHud && !isInputBlockedByForcedHidden()) {
            autoHideController?.notifyUserActivity()
        }
        scheduleIsolatedInteractionSafetyResetTimer()
        if (isDoubleClick) {
            suppressNextDoubleClickOnce = true
            isolatedDoubleClickSuppressed = true
        } else {
            suppressNextDoubleClickOnce = false
            isolatedDoubleClickSuppressed = false
        }
    }

    internal fun endIsolatedInteraction() {
        if (isDisposed) return
        isolatedInteractionActive = false
        clearIsolatedInteractionResetTimer()
    }

    fun handlePointerEnter(event: PointerEvent = PointerEvent()) {
        if (isDisposed || isInputBlockedByForcedHidden() || event.isLayoutReconciled) return
        autoHideController?.notifyUserActivity()
    }

    fun handlePointerLeave(event: PointerEvent = PointerEvent()) {
        if (isDisposed || isInputBlockedByForcedHidden()) return
        autoHideController?.notifyPointerLeave()
    }

    /**
     * Dispatches a [KeyEvent] against registered [OverlayShortcutBinding]s unless a text input is focused.
     * Returns `true` if a shortcut matched and was executed.
     */
    fun handleKeyDown(
        event: KeyEvent,
        state: OverlayState,
        actions: OverlayActions,
        isTextInputFocused: Boolean = isTextInputFocusedProvider()
    ): Boolean {
        if (isDisposed || event.isPropagationStopped || isInputBlockedByForcedHidden()) {
            return false
        }
        val effectiveTextInputFocused = isTextInputFocused || event.isTargetTextInput
        if (!effectiveTextInputFocused && StyledSlider.resolveFocusedSliderForNavigationKey(event) != null) {
            return false
        }
        val matched = shortcuts.lastOrNull { binding ->
            !(effectiveTextInputFocused && !binding.allowInTextInput) &&
                binding.enabled() &&
                binding.matches(event)
        } ?: return false
        event.stopPropagation()
        event.preventDefault()
        autoHideController?.notifyUserActivity()
        matched.action(state, actions)
        return true
    }

    /**
     * Binds pointer stage-gesture listeners (drag, click, double-click, hover) on [component]
     * without overwriting keyboard listeners. Idempotent per component.
     */
    fun bindStageSurface(
        component: AbstractComponent,
        stateProvider: () -> OverlayState,
        actionsProvider: () -> OverlayActions
    ) {
        if (component.getAttribute(STAGE_SURFACE_ATTR) == "true") return
        component.setAttribute(STAGE_SURFACE_ATTR, "true")

        component.onPointerDown = { event ->
            if (!event.isPropagationStopped) {
                handlePointerDown(event)
            }
        }
        component.onPointerMove = { event ->
            if (!event.isPropagationStopped) {
                handlePointerMove(event)
            }
        }
        component.onPointerUp = { event ->
            if (!event.isPropagationStopped) {
                handlePointerUp(event)
            }
        }
        component.onClick = {
            handlePointerClickInternal(component, stateProvider, actionsProvider)
        }
        component.onDoubleClick = {
            handlePointerDoubleClickInternal(component, stateProvider, actionsProvider)
        }
        component.onPointerEnter = { event ->
            handlePointerEnter(event)
        }
        component.onPointerLeave = { event ->
            handlePointerLeave(event)
        }
    }

    /**
     * Idempotently wraps an interactive control [component] (button, seek bar, volume slider,
     * titlebar, or popover) so pointer presses, moves, releases, clicks, and double-clicks wake
     * the HUD without triggering stage window drag, play/pause, or fullscreen toggles.
     */
    fun isolateInteractiveComponent(component: AbstractComponent) {
        if (component.getAttribute(ISOLATED_ATTR) == "true") return
        component.setAttribute(ISOLATED_ATTR, "true")

        val prevDown = component.onPointerDown
        val prevMove = component.onPointerMove
        val prevUp = component.onPointerUp
        val prevClick = component.onClick
        val prevDoubleClick = component.onDoubleClick

        component.onPointerDown = { event ->
            clearIsolatedClickResetTimer()
            isolatedClickSuppressed = true
            notifyIsolatedInteraction(isDoubleClick = false, wakeHud = true)
            try {
                prevDown?.invoke(event)
            } finally {
                event.stopPropagation()
            }
        }
        component.onPointerMove = { event ->
            if (!isInputBlockedByForcedHidden()) {
                autoHideController?.notifyUserActivity()
            }
            try {
                prevMove?.invoke(event)
            } finally {
                event.stopPropagation()
            }
        }
        component.onPointerUp = { event ->
            isolatedClickSuppressed = true
            try {
                prevUp?.invoke(event)
            } finally {
                event.stopPropagation()
                scheduleIsolatedClickSuppressReset()
                endIsolatedInteraction()
            }
        }
        component.onClick = {
            isolatedClickSuppressed = true
            notifyIsolatedInteraction(isDoubleClick = false, wakeHud = true)
            try {
                prevClick?.invoke()
            } finally {
                scheduleIsolatedClickSuppressReset()
                endIsolatedInteraction()
            }
        }
        component.onDoubleClick = {
            notifyIsolatedInteraction(isDoubleClick = true, wakeHud = true)
            try {
                prevDoubleClick?.invoke()
            } finally {
                endIsolatedInteraction()
            }
        }
        if (component is Composite) {
            for (child in component.internalCompositeChildren()) {
                isolateInteractiveComponent(child)
            }
        }
    }

    /**
     * Binds pointer and keyboard listeners on [component] to route events through this [OverlayInputRouter].
     */
    fun bindToComponent(
        component: AbstractComponent,
        stateProvider: () -> OverlayState,
        actionsProvider: () -> OverlayActions
    ) {
        bindStageSurface(component, stateProvider, actionsProvider)
        if (boundComponent !== component) {
            disposeRegistryDisposables()
            boundComponent = component
        }
        boundStateProvider = stateProvider
        boundActionsProvider = actionsProvider
        syncAllShortcutsToBoundComponent()
        component.onKeyDown = { event ->
            handleKeyDown(event, stateProvider(), actionsProvider())
        }
    }

    private fun syncAllShortcutsToBoundComponent() {
        disposeRegistryDisposables()
        for (binding in shortcuts) {
            registerBindingToBoundComponent(binding)
        }
    }

    private fun registerBindingToBoundComponent(binding: OverlayShortcutBinding) {
        val component = boundComponent ?: return
        if (isDisposed || component.isDisposed) return
        registryDisposables.remove(binding.id)?.dispose()
        val disposable = component.shortcuts.register(
            KeyShortcutBinding(
                id = binding.id,
                shortcut = binding.toKeyShortcut(),
                allowInTextInput = binding.allowInTextInput,
                enabled = {
                    !isDisposed &&
                        !isInputBlockedByForcedHidden() &&
                        (binding.allowInTextInput || !isTextInputFocusedProvider()) &&
                        binding.enabled()
                },
                action = { event ->
                    val state = boundStateProvider?.invoke()
                    val actions = boundActionsProvider?.invoke()
                    if (isDisposed || state == null || actions == null || isInputBlockedByForcedHidden()) {
                        false
                    } else if (!binding.allowInTextInput && (event.isTargetTextInput || isTextInputFocusedProvider())) {
                        false
                    } else if (!binding.enabled()) {
                        false
                    } else {
                        event.stopPropagation()
                        event.preventDefault()
                        autoHideController?.notifyUserActivity()
                        binding.action(state, actions)
                        true
                    }
                }
            )
        )
        registryDisposables[binding.id] = disposable
    }

    private fun disposeRegistryDisposables() {
        if (registryDisposables.isEmpty()) return
        for (disposable in registryDisposables.values.toList()) {
            disposable.dispose()
        }
        registryDisposables.clear()
    }

    fun cancelPendingClickTimer() {
        val id = pendingClickTimerId
        pendingClickTimerId = -1
        if (id > 0) {
            UiTimerScheduler.clearTimer(id)
        }
    }

    private fun scheduleIsolatedInteractionSafetyResetTimer() {
        clearIsolatedInteractionResetTimer()
        isolatedInteractionResetTimerId = UiTimerScheduler.setTimeout(ISOLATED_INTERACTION_FALLBACK_MS) {
            isolatedInteractionResetTimerId = -1
            if (!isInteractiveDragActiveProvider()) {
                isolatedInteractionActive = false
            }
        }
    }

    private fun markClickHandledInCurrentGesture(source: AbstractComponent?) {
        clickHandledInCurrentGesture = true
        lastClickSource = source
    }

    private fun markDoubleClickHandledInCurrentGesture(source: AbstractComponent?) {
        doubleClickHandledInCurrentGesture = true
        lastDoubleClickSource = source
    }

    private fun scheduleIsolatedClickSuppressReset() {
        clearIsolatedClickResetTimer()
        isolatedClickResetTimerId = UiTimerScheduler.setTimeout(0) {
            isolatedClickResetTimerId = -1
            isolatedClickSuppressed = false
        }
    }

    private fun clearIsolatedClickResetTimer() {
        val id = isolatedClickResetTimerId
        isolatedClickResetTimerId = -1
        if (id > 0) {
            UiTimerScheduler.clearTimer(id)
        }
    }

    private fun scheduleDragClickSuppressResetTimer(delayMs: Int) {
        clearDragClickSuppressResetTimer()
        dragClickSuppressResetTimerId = UiTimerScheduler.setTimeout(delayMs) {
            dragClickSuppressResetTimerId = -1
            suppressClickAfterStageDrag = false
            stageDragTriggered = false
        }
    }

    private fun clearDragClickSuppressResetTimer() {
        val id = dragClickSuppressResetTimerId
        dragClickSuppressResetTimerId = -1
        if (id > 0) {
            UiTimerScheduler.clearTimer(id)
        }
    }

    private fun clearIsolatedInteractionResetTimer() {
        val id = isolatedInteractionResetTimerId
        isolatedInteractionResetTimerId = -1
        if (id > 0) {
            UiTimerScheduler.clearTimer(id)
        }
    }

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        disposeRegistryDisposables()
        boundComponent = null
        boundStateProvider = null
        boundActionsProvider = null
        stagePressActive = false
        stageDragTriggered = false
        suppressClickAfterStageDrag = false
        isolatedInteractionActive = false
        clearIsolatedClickResetTimer()
        isolatedClickSuppressed = false
        isolatedDoubleClickSuppressed = false
        suppressNextDoubleClickOnce = false
        clickHandledInCurrentGesture = false
        lastClickSource = null
        doubleClickHandledInCurrentGesture = false
        lastDoubleClickSource = null
        clearDragClickSuppressResetTimer()
        clearIsolatedClickResetTimer()
        clearIsolatedInteractionResetTimer()
        cancelPendingClickTimer()
        cancelTouchEdgeSequence()
        lastStagePointerX = null
    }

    companion object {
        const val DEFAULT_CLICK_DEBOUNCE_MS: Int = 250
        const val DEFAULT_DOUBLE_TAP_WINDOW_MS: Int = 280
        const val DEFAULT_EDGE_TAP_CONTINUATION_MS: Int = 750
        const val DEFAULT_EDGE_TAP_SIDE_FRACTION: Float = 0.42f
        const val DEFAULT_DRAG_SLOP_PX: Float = 5f
        private const val ISOLATED_INTERACTION_FALLBACK_MS: Int = 300
        private const val ISOLATED_ATTR: String = "data-overlay-input-isolated"
        private const val STAGE_SURFACE_ATTR: String = "data-overlay-stage-surface"
    }
}

package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.UiTimerScheduler

/**
 * Lifecycle-bound controller managing auto-hide timers, `.hidden` CSS class toggling on
 * [targetComponent] (driving `@keyframes overlayFadeIn` / `overlayFadeOut` in `overlay/style.scss`),
 * generic pinning reasons (`setPinned(reason, pinned)`), and unified [forcedVisibility] overrides.
 */
class AutoHideController(
    var spec: AutoHideSpec = AutoHideSpec(),
    var targetComponent: AbstractComponent? = null,
    var onVisibilityChanged: ((visible: Boolean, opacity: Float) -> Unit)? = null
) : Disposable {

    private val pinnedReasons = linkedSetOf<String>()
    internal val visibilityObservers = mutableListOf<(visible: Boolean, opacity: Float) -> Unit>()
    internal val forcedVisibilityObservers = mutableListOf<(Boolean?) -> Unit>()
    private var activeTimerId: Int = -1

    internal var extraHiddenClass: String? = null
    internal var suppressExtraHiddenClassOnce: Boolean = false

    override var isDisposed: Boolean = false
        private set

    val delayMs: Int
        get() = spec.delayMs

    val fadeInMs: Int
        get() = spec.fadeInMs

    val fadeOutMs: Int
        get() = spec.fadeOutMs

    var isOverlayVisible: Boolean = true
        private set

    var currentOpacity: Float = 1.0f
        private set

    private fun syncClass(target: AbstractComponent, className: String, present: Boolean) {
        if (present) {
            if (!target.hasClass(className)) target.addClass(className)
        } else {
            if (target.hasClass(className)) target.removeClass(className)
        }
    }

    private fun syncVisibleAndOpacityAttr(target: AbstractComponent, visible: Boolean, opacityAttr: String) {
        if (target.isVisible != visible) target.isVisible = visible
        if (target.getAttribute("data-hud-opacity") != opacityAttr) {
            target.setAttribute("data-hud-opacity", opacityAttr)
        }
    }

    /**
     * Unified visibility override:
     * - `true`: locks overlay visible (disables auto-hide timer, tap-hide, and pointer-leave hide).
     * - `false`: locks overlay hidden and suppresses input/wakes while keeping persistent layers visible.
     * - `null`: auto-hide mode (default).
     */
    var forcedVisibility: Boolean? = null
        set(value) {
            if (isDisposed || field == value) return
            val previous = field
            field = value
            when (value) {
                true -> {
                    cancelAutoHideTimer()
                    val changed = !isOverlayVisible ||
                        currentOpacity < 1.0f ||
                        targetComponent?.isVisible == false ||
                        targetComponent?.hasClass(HIDDEN_CLASS) == true
                    val fadeInDuration = spec.fadeInMs.coerceAtLeast(0)
                    lastTransitionDurationMs = fadeInDuration
                    isOverlayVisible = true
                    currentOpacity = 1.0f
                    targetComponent?.let { target ->
                        syncVisibleAndOpacityAttr(target, true, "1.0")
                        syncClass(target, INSTANT_FADE_CLASS, fadeInDuration <= 0)
                        syncClass(target, KEEP_CURSOR_CLASS, !spec.hideCursorWhenOverlayHidden)
                        syncClass(target, HIDDEN_CLASS, false)
                    }
                    if (changed) {
                        notifyVisibilityUpdate(visible = true, opacity = 1.0f)
                    }
                }
                false -> {
                    cancelAutoHideTimer()
                    lastTransitionDurationMs = 0
                    val changed = isOverlayVisible ||
                        currentOpacity > 0.0f ||
                        targetComponent?.isVisible != false ||
                        targetComponent?.hasClass(HIDDEN_CLASS) != true
                    isOverlayVisible = false
                    currentOpacity = 0.0f
                    targetComponent?.let { target ->
                        syncClass(target, INSTANT_FADE_CLASS, true)
                        syncClass(target, HIDDEN_CLASS, true)
                        syncVisibleAndOpacityAttr(target, false, "0.0")
                    }
                    if (changed) {
                        notifyVisibilityUpdate(visible = false, opacity = 0.0f)
                    }
                }
                null -> {
                    if (previous == false) {
                        targetComponent?.isVisible = true
                        showOverlay(scheduleHide = !isPinned)
                    } else if (previous == true && isOverlayVisible && !isPinned && spec.delayMs > 0) {
                        scheduleAutoHideTimer()
                    }
                }
            }
            notifyForcedVisibilityObservers(value)
        }

    internal var lastTransitionDurationMs: Int = 0
        private set

    val isPinned: Boolean
        get() = pinnedReasons.isNotEmpty()

    val activePinReasons: Set<String>
        get() = pinnedReasons.toSet()

    /**
     * Pins or unpins the overlay for a generic [reason] (such as `"popover-open"`, `"scrubbing"`, `"curtain"`).
     * While any pin reason is active, the auto-hide timer is paused and the overlay remains visible
     * (unless [forcedVisibility] is `false`).
     */
    fun setPinned(reason: String, pinned: Boolean) {
        if (isDisposed) return
        val normalized = reason.trim()
        if (normalized.isEmpty()) return
        if (pinned) {
            pinnedReasons.add(normalized)
            cancelAutoHideTimer()
            if (forcedVisibility != false && !isOverlayVisible) {
                showOverlay(scheduleHide = false)
            }
        } else {
            val removed = pinnedReasons.remove(normalized)
            if (removed && forcedVisibility == null && !isPinned && isOverlayVisible) {
                scheduleAutoHideTimer()
            }
        }
    }

    fun clearAllPins() {
        if (isDisposed) return
        val hadPins = pinnedReasons.isNotEmpty()
        pinnedReasons.clear()
        if (hadPins && forcedVisibility == null && isOverlayVisible) {
            scheduleAutoHideTimer()
        }
    }

    /**
     * Shows [targetComponent] by removing `"hidden"` cleanly and optionally starts the [delayMs]
     * auto-hide countdown.
     */
    fun showOverlay(scheduleHide: Boolean = true) {
        if (isDisposed || forcedVisibility == false) return
        cancelAutoHideTimer()
        val changed = !isOverlayVisible || currentOpacity < 1.0f || targetComponent?.hasClass(HIDDEN_CLASS) == true
        val fadeInDuration = spec.fadeInMs.coerceAtLeast(0)
        lastTransitionDurationMs = fadeInDuration
        isOverlayVisible = true
        currentOpacity = 1.0f
        targetComponent?.let { target ->
            syncVisibleAndOpacityAttr(target, true, "1.0")
            if (changed) {
                syncClass(target, INSTANT_FADE_CLASS, fadeInDuration <= 0)
            }
            syncClass(target, KEEP_CURSOR_CLASS, !spec.hideCursorWhenOverlayHidden)
            val extra = extraHiddenClass
            val hasHidden = target.hasClass(HIDDEN_CLASS)
            val hasExtra = extra != null && target.hasClass(extra)
            if (hasHidden && hasExtra && extra != null) {
                target.removeClass("$HIDDEN_CLASS $extra")
            } else {
                if (hasHidden) target.removeClass(HIDDEN_CLASS)
                if (hasExtra && extra != null) target.removeClass(extra)
            }
        }
        if (changed) {
            notifyVisibilityUpdate(visible = true, opacity = 1.0f)
        }
        if (scheduleHide && forcedVisibility == null && !isPinned && spec.delayMs > 0) {
            scheduleAutoHideTimer()
        }
    }

    /**
     * Hides [targetComponent] by adding `"hidden"`, letting CSS `@keyframes overlayFadeOut`
     * (or instant snap when [instant] is `true` or [AutoHideSpec.fadeOutMs] <= 0) handle opacity,
     * pointer-events, and cursor hiding declaratively.
     */
    fun hideOverlay(instant: Boolean = false) {
        if (isDisposed || forcedVisibility == true) return
        cancelAutoHideTimer()
        if (isPinned && forcedVisibility != false) return
        val changed = isOverlayVisible || currentOpacity > 0.0f || targetComponent?.hasClass(HIDDEN_CLASS) != true
        val fadeOutDuration = if (instant) 0 else spec.fadeOutMs.coerceAtLeast(0)
        lastTransitionDurationMs = fadeOutDuration
        isOverlayVisible = false
        currentOpacity = 0.0f
        targetComponent?.let { target ->
            syncVisibleAndOpacityAttr(target, forcedVisibility != false, "0.0")
            if (changed || instant) {
                syncClass(target, INSTANT_FADE_CLASS, fadeOutDuration <= 0)
            }
            syncClass(target, KEEP_CURSOR_CLASS, !spec.hideCursorWhenOverlayHidden)
            val extra = extraHiddenClass
            val includeExtra = extra != null &&
                !suppressExtraHiddenClassOnce &&
                forcedVisibility == null &&
                spec.hideCursorWhenOverlayHidden
            val needHidden = !target.hasClass(HIDDEN_CLASS)
            val needExtra = includeExtra && extra != null && !target.hasClass(extra)
            if (needHidden && needExtra && extra != null) {
                target.addClass("$HIDDEN_CLASS $extra")
            } else {
                if (needHidden) target.addClass(HIDDEN_CLASS)
                if (needExtra && extra != null) target.addClass(extra)
            }
        }
        if (changed) {
            notifyVisibilityUpdate(visible = false, opacity = 0.0f)
        }
    }

    /**
     * Notifies the controller of user pointer/keyboard activity, showing the overlay and resetting
     * the [delayMs] auto-hide countdown (unless locked by [forcedVisibility]).
     */
    fun notifyUserActivity() {
        if (isDisposed || forcedVisibility == false) return
        showOverlay(scheduleHide = (forcedVisibility == null && !isPinned))
    }

    /**
     * Notifies the controller that the pointer left the overlay host bounds.
     */
    fun notifyPointerLeave() {
        if (isDisposed || forcedVisibility != null) return
        if (!isPinned && spec.hideImmediatelyOnPointerLeave) {
            hideOverlay(instant = false)
        }
    }

    /**
     * Toggles overlay visibility in response to a touch tap (respecting [AutoHideSpec.instantHideOnTap]).
     */
    fun toggleVisibilityByTap() {
        if (isDisposed || forcedVisibility != null) return
        if (isOverlayVisible) {
            if (!isPinned) {
                hideOverlay(instant = spec.instantHideOnTap)
            }
        } else {
            showOverlay(scheduleHide = !isPinned)
        }
    }

    private fun notifyVisibilityUpdate(visible: Boolean, opacity: Float) {
        onVisibilityChanged?.invoke(visible, opacity)
        notifyVisibilityObservers(visible, opacity)
    }

    private fun scheduleAutoHideTimer() {
        cancelAutoHideTimer()
        if (isDisposed || forcedVisibility != null || isPinned || spec.delayMs <= 0) return
        val timerCallback = {
            activeTimerId = -1
            if (!isDisposed && forcedVisibility == null && !isPinned) {
                hideOverlay(instant = false)
            }
        }
        activeTimerId = targetComponent?.setTimeout(spec.delayMs, timerCallback)
            ?: UiTimerScheduler.setTimeout(spec.delayMs, timerCallback)
    }

    fun cancelAutoHideTimer() {
        val id = activeTimerId
        activeTimerId = -1
        if (id > 0) {
            targetComponent?.clearTimeout(id)
            UiTimerScheduler.clearTimer(id)
        }
    }

    private fun notifyVisibilityObservers(visible: Boolean, opacity: Float) {
        for (observer in visibilityObservers.toList()) {
            observer(visible, opacity)
        }
    }

    private fun notifyForcedVisibilityObservers(forced: Boolean?) {
        for (observer in forcedVisibilityObservers.toList()) {
            observer(forced)
        }
    }

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        cancelAutoHideTimer()
        targetComponent?.cancelAnimations()
        visibilityObservers.clear()
        forcedVisibilityObservers.clear()
        pinnedReasons.clear()
    }

    companion object {
        const val HIDDEN_CLASS: String = "hidden"
        const val INSTANT_FADE_CLASS: String = "overlay-instant-fade"
        const val KEEP_CURSOR_CLASS: String = "overlay-keep-cursor"
    }
}

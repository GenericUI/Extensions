package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val overlayAutoHideAndElementsCoverageSuite: JestSuiteNode = jestSuite("OverlayAutoHideAndElementsCoverageTest") {

    it("AutoHideController manages pinning, PiP suppression, tap toggle, pointer leave, and timer disposal", timeoutMs = 10_000L) {
        UiTimerScheduler.clearAllTimers()
        val target = Container("hud-target")
        val events = mutableListOf<Pair<Boolean, Float>>()
        val ctrl = AutoHideController(
            spec = AutoHideSpec(
                delayMs = 2000,
                fadeInMs = 150,
                fadeOutMs = 250,
                hideImmediatelyOnPointerLeave = true,
                hideCursorWhenOverlayHidden = true,
                instantHideOnTap = true
            ),
            targetComponent = target,
            onVisibilityChanged = { visible, opacity -> events.add(visible to opacity) }
        )

        ctrl.hideOverlay(instant = false)
        expect(ctrl.isOverlayVisible).toBe(false)
        expect(target.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)

        ctrl.showOverlay(scheduleHide = true)
        expect(ctrl.isOverlayVisible).toBe(true)
        expect(target.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)

        // Pinning blocks hideOverlay and pointer-leave auto-hide
        ctrl.setPinned("scrubbing", true)
        expect(ctrl.isPinned).toBe(true)
        ctrl.hideOverlay(instant = true)
        expect(ctrl.isOverlayVisible).toBe(true)
        ctrl.notifyPointerLeave()
        expect(ctrl.isOverlayVisible).toBe(true)

        ctrl.setPinned("scrubbing", false)
        expect(ctrl.isPinned).toBe(false)
        ctrl.notifyPointerLeave()
        expect(ctrl.isOverlayVisible).toBe(false)

        ctrl.toggleVisibilityByTap()
        expect(ctrl.isOverlayVisible).toBe(true)
        ctrl.toggleVisibilityByTap()
        expect(ctrl.isOverlayVisible).toBe(false)

        ctrl.notifyUserActivity()
        expect(ctrl.isOverlayVisible).toBe(true)

        // forcedVisibility = true locks visible across hideOverlay, pointer-leave, tap toggle, and timers
        ctrl.forcedVisibility = true
        expect(ctrl.forcedVisibility).toBe(true)
        expect(ctrl.isOverlayVisible).toBe(true)
        expect(target.isVisible).toBe(true)
        ctrl.hideOverlay(instant = true)
        expect(ctrl.isOverlayVisible).toBe(true)
        ctrl.notifyPointerLeave()
        expect(ctrl.isOverlayVisible).toBe(true)
        ctrl.toggleVisibilityByTap()
        expect(ctrl.isOverlayVisible).toBe(true)
        UiTimerScheduler.advanceTimeBy(3000)
        expect(ctrl.isOverlayVisible).toBe(true)

        // Transitioning true -> null resumes auto-hide mode
        ctrl.forcedVisibility = null
        expect(ctrl.forcedVisibility).toBeNull()
        UiTimerScheduler.advanceTimeBy(2100)
        expect(ctrl.isOverlayVisible).toBe(false)

        ctrl.notifyUserActivity()
        expect(ctrl.isOverlayVisible).toBe(true)

        // forcedVisibility = false locks hidden across showOverlay, activity, tap toggle, and pinning
        ctrl.setPinned("menu", true)
        ctrl.forcedVisibility = false
        expect(ctrl.forcedVisibility).toBe(false)
        expect(ctrl.isOverlayVisible).toBe(false)
        expect(target.isVisible).toBe(false)
        ctrl.showOverlay(scheduleHide = false)
        ctrl.notifyUserActivity()
        ctrl.toggleVisibilityByTap()
        expect(ctrl.isOverlayVisible).toBe(false)
        expect(target.isVisible).toBe(false)

        // Transitioning false -> null restores visibility and auto-hide mode
        ctrl.clearAllPins()
        ctrl.forcedVisibility = null
        expect(ctrl.forcedVisibility).toBeNull()
        expect(ctrl.isOverlayVisible).toBe(true)
        expect(target.isVisible).toBe(true)
        expect(ctrl.isPinned).toBe(false)

        ctrl.dispose()
        expect(ctrl.isDisposed).toBe(true)
        UiTimerScheduler.clearAllTimers()
    }

    it("OverlayBufferedRange and OverlayElementRegistry compute ranges and register factories", timeoutMs = 10_000L) {
        val r1 = OverlayBufferedRange(0.0, 25.0)
        val r2 = OverlayBufferedRange(40.0, 80.0)
        expect(r1.durationSec).toBe(25.0)
        expect(r2.durationSec).toBe(40.0)

        val registry = OverlayExtension.elementRegistry
        val testHost = OverlayHostBox()
        val ctx = OverlayContext(host = testHost)
        val factory = OverlayElementFactory { context ->
            OverlayElement(
                component = Container("custom-play-pause").apply {
                    setAttribute("data-theme", context.effectiveThemeColorHex)
                },
                elementId = "play-pause"
            )
        }
        registry.register("play-pause", factory)
        try {
            expect("play-pause" in registry).toBe(true)
            expect(registry.registeredTypeIds().contains("play-pause")).toBe(true)
            val element = registry.create("play-pause", ctx)
            expect(element.elementId).toBe("play-pause")
            val missing = registry.createOrNull("nonexistent-overlay-element", ctx)
            expect(missing).toBeNull()
        } finally {
            expect(registry.unregister("play-pause")).toBe(true)
            testHost.dispose()
        }
    }
}

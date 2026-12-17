package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.core.ComponentWrapper
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val overlayExtensionSystemStyleSuite: JestSuiteNode = jestSuite("OverlayExtensionSystemStyleTest") {
    beforeEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        OverlayExtension.activeApplication = null
        OverlayExtension.defaultThemeColorHex = "#0d6efd"
    }

    afterEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        OverlayExtension.activeApplication = null
        OverlayExtension.defaultThemeColorHex = "#0d6efd"
    }

    it("testOverlayExtensionPureOverlayAndHostBoxAreTransparentWithNoDefaultOverlay", timeoutMs = 10_000L) {
        val target = Container("gui-target").apply {
            style.width = CssLength.px(1280)
            style.height = CssLength.px(720)
        }
        val host = OverlayHostBox(content = target)
        host.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(host.overlay).toBeNull()
        expect((host as ComponentWrapper).wrappedComponent === target).toBe(true)
        expect(host.surfaceThemeOverride).toEqual(ThemeMode.DARK)
        expect(host.targetComponent === target).toBe(true)
        expect(host.contentComponent === target).toBe(true)
        expect(host.style.backgroundColor).toBeNull()
        expect(host.computedStyle?.backgroundColor).toEqual(RgbaColor.TRANSPARENT)
        expect(host.overlayRoot.computedStyle?.backgroundColor).toEqual(RgbaColor.TRANSPARENT)
        expect(host.persistentOverlayRoot.computedStyle?.backgroundColor).toEqual(RgbaColor.TRANSPARENT)
        expect(kotlin.math.abs((host.persistentOverlayRoot.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(host.persistentOverlayRoot.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(host.overlayRoot.style.zIndex).toEqual(10)
        expect(host.persistentOverlayRoot.style.zIndex).toEqual(5)
        expect(host.overlayRoot.style.pointerEvents).toEqual(CssPointerEvents.NONE)
        expect(host.overlayRoot.style.width).toEqual(CssLength.px(1280))
        expect(host.overlayRoot.style.height).toEqual(CssLength.px(720))
        expect(host.persistentOverlayRoot.style.width).toEqual(CssLength.px(1280))
        expect(host.persistentOverlayRoot.style.height).toEqual(CssLength.px(720))

        val overlay = OverlayExtension.createOverlay(tagName = "test-overlay", host = host)
        host.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(overlay.hasClass("overlay-fading-root")).toBe(true)
        expect(overlay.style.backgroundColor).toBeNull()
        expect(overlay.computedStyle?.backgroundColor).toEqual(RgbaColor.TRANSPARENT)
        expect(host.overlayRoot.style.zIndex).toEqual(10)
        expect(host.overlayRoot.style.pointerEvents).toBeNull()
        expect(host.overlayRoot.resolveEffectiveStyle().pointerEventsEnabled).toBe(true)
        expect(host.overlay === overlay).toBe(true)
        expect(overlay.targetWidthPx).toEqual(1280)
        expect(overlay.targetHeightPx).toEqual(720)
        expect(overlay.style.width).toEqual(CssLength.px(1280))
        expect(overlay.style.height).toEqual(CssLength.px(720))

        host.detachOverlay()
        expect(host.overlay).toBeNull()
        host.dispose()
    }

    it("testAutoHideTogglesHiddenClassAndResolvesCssKeyframesCleanly", timeoutMs = 10_000L) {
        val sheet = OverlayExtension.defaultStyleSheet()
        expect(sheet.rules.isNotEmpty()).toBe(true)
        expect(sheet.keyframes.containsKey("overlayFadeIn")).toBe(true)
        expect(sheet.keyframes.containsKey("overlayFadeOut")).toBe(true)

        val hudLayer = Container("hud-layer").apply {
            addClass("overlay-fading-root")
        }
        hudLayer.applyStyleSheet(sheet)
        val controller = AutoHideController(
            spec = AutoHideSpec(delayMs = 3000, fadeInMs = 200, fadeOutMs = 280, hideCursorWhenOverlayHidden = true),
            targetComponent = hudLayer
        )

        expect(hudLayer.isVisible).toBe(true)
        expect(hudLayer.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(kotlin.math.abs((hudLayer.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(hudLayer.computedStyle?.pointerEventsEnabled).toEqual(true)

        // Hide toggles .hidden CSS class cleanly while keeping target mounted with CSS opacity: 0 & cursor: none
        controller.hideOverlay(instant = false)
        expect(hudLayer.isVisible).toBe(true)
        expect(controller.isOverlayVisible).toBe(false)
        expect(hudLayer.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)
        expect(hudLayer.hasClass(AutoHideController.INSTANT_FADE_CLASS)).toBe(false)
        expect(hudLayer.getAttribute("data-hud-opacity")).toEqual("0.0")
        expect(kotlin.math.abs((hudLayer.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(hudLayer.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(hudLayer.computedStyle?.cursor).toEqual(CssCursor.NONE)

        // Show removes .hidden CSS class cleanly and restores pointer-events & opacity: 1
        controller.showOverlay(scheduleHide = false)
        expect(controller.isOverlayVisible).toBe(true)
        expect(hudLayer.isVisible).toBe(true)
        expect(hudLayer.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(hudLayer.getAttribute("data-hud-opacity")).toEqual("1.0")
        expect(kotlin.math.abs((hudLayer.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(hudLayer.computedStyle?.pointerEventsEnabled).toEqual(true)

        // Instant hide/show toggles .overlay-instant-fade and .hidden cleanly
        controller.hideOverlay(instant = true)
        expect(controller.isOverlayVisible).toBe(false)
        expect(hudLayer.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)
        expect(hudLayer.hasClass(AutoHideController.INSTANT_FADE_CLASS)).toBe(true)
        controller.showOverlay(scheduleHide = false)
        expect(controller.isOverlayVisible).toBe(true)
        expect(hudLayer.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)

        // Zero-duration AutoHideSpec marks instant fade
        val zeroFadeHud = Container("zero-fade").apply {
            addClass("overlay-fading-root")
        }
        zeroFadeHud.applyStyleSheet(sheet)
        val zeroFadeController = AutoHideController(
            spec = AutoHideSpec(delayMs = 1000, fadeInMs = 0, fadeOutMs = 0),
            targetComponent = zeroFadeHud
        )
        zeroFadeController.hideOverlay(instant = false)
        expect(zeroFadeController.isOverlayVisible).toBe(false)
        expect(zeroFadeHud.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)
        expect(zeroFadeHud.hasClass(AutoHideController.INSTANT_FADE_CLASS)).toBe(true)
        zeroFadeController.showOverlay(scheduleHide = false)
        expect(zeroFadeHud.isVisible).toBe(true)
        expect(zeroFadeHud.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(zeroFadeHud.hasClass(AutoHideController.INSTANT_FADE_CLASS)).toBe(true)

        // Calling notifyUserActivity / showOverlay when already visible must NOT strip INSTANT_FADE_CLASS
        zeroFadeController.spec = zeroFadeController.spec.copy(fadeInMs = 200)
        zeroFadeController.notifyUserActivity()
        expect(zeroFadeHud.hasClass(AutoHideController.INSTANT_FADE_CLASS)).toBe(true)

        zeroFadeController.dispose()
        controller.dispose()
    }
}

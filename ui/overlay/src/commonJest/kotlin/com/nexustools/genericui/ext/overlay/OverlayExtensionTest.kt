package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayerSizingMode
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.ComponentWrapper
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.overlay.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.sass.SassCompiler
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.window.WindowPresentationMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val overlayExtensionSuite: JestSuiteNode = jestSuite("OverlayExtensionTest") {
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


    it("testOverlayTimeFormatterMinutesAndForcedHoursAndUnknown", timeoutMs = 10_000L) {

        expect(OverlayTimeFormatter.formatPosition(5.0, 120.0)).toEqual("0:05")
        expect(OverlayTimeFormatter.formatDuration(5.0, 120.0)).toEqual("2:00")
        expect(OverlayTimeFormatter.formatPositionAndDuration(5.0, 120.0)).toEqual("0:05 / 2:00")
        expect(OverlayTimeFormatter.formatDuration(5.0, 0.0)).toEqual("--:--")
        expect(OverlayTimeFormatter.formatPosition(300.0, 3600.0)).toEqual("0:05:00")
        expect(OverlayTimeFormatter.formatDuration(300.0, 3600.0)).toEqual("1:00:00")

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


    it("testOverlayFillAndFloatingLayersAndRenderResizeSynchronization", timeoutMs = 10_000L) {

        val overlay = Overlay()
        val fillChild = Container("gui-fill-child")
        val floatChild = Container("gui-float-child")

        val fillElement = overlay.addElement(
            component = fillChild,
            constraint = LayerConstraint.fill(zIndex = 2, passThroughPointerEvents = true)
        )
        var lastRenderFrameTs = -1L
        var lastResizeW = -1
        var lastResizeH = -1

        val floatElement = object : OverlayElement(
            elementId = "floating-bubble",
            component = floatChild,
            constraint = LayerConstraint.float(
                alignment = LayerAlignment.BOTTOM_START,
                offsetXPx = 24,
                offsetYPx = -36,
                zIndex = 5
            )
        ) {
            override fun onTargetRenderFrame(frameTimestampMs: Long, targetWidthPx: Int, targetHeightPx: Int) {
                lastRenderFrameTs = frameTimestampMs
            }

            override fun onTargetResize(targetWidthPx: Int, targetHeightPx: Int) {
                lastResizeW = targetWidthPx
                lastResizeH = targetHeightPx
            }
        }
        overlay.addElement(floatElement)

        expect(overlay.elements.size).toEqual(2)
        expect(overlay.elements[0] === fillElement).toBe(true)
        expect(overlay.getElement("floating-bubble") === floatElement).toBe(true)
        expect(overlay.getLayerConstraint(fillChild)?.sizingMode).toEqual(LayerSizingMode.FILL)
        expect(overlay.getLayerConstraint(floatChild)?.sizingMode).toEqual(LayerSizingMode.FLOAT)
        expect(overlay.getLayerConstraint(floatChild)?.alignment).toEqual(LayerAlignment.BOTTOM_START)

        val host = OverlayHostBox(initialOverlay = overlay)
        host.syncWithTargetResize(1920, 1080)
        expect(overlay.targetWidthPx).toEqual(1920)
        expect(overlay.targetHeightPx).toEqual(1080)
        expect(lastResizeW).toEqual(1920)
        expect(lastResizeH).toEqual(1080)

        host.syncWithTargetRender(frameTimestampMs = 42_000L)
        expect(overlay.lastFrameTimestampMs).toEqual(42_000L)
        expect(lastRenderFrameTs).toEqual(42_000L)

        expect(overlay.removeElement("floating-bubble")).toBe(true)
        expect(overlay.elements.size).toEqual(1)
        expect(overlay.getElement("floating-bubble")).toBeNull()
        host.dispose()

    }


    it("testAutoHideAndKeyboardShortcutRouting", timeoutMs = 10_000L) {

        val overlay = Overlay()
        expect(overlay.inputRouter.registeredShortcuts.isEmpty()).toBe(true)
        MediaOverlayShortcuts.install(overlay.inputRouter)

        var playPauseCount = 0
        var fullscreenCount = 0
        var muteCount = 0
        var lastSeekSec = -1.0

        overlay.updateState(
            MediaOverlayState.applyTo(
                OverlayState(title = "Demo Video"),
                MediaOverlayState(
                    isPlaying = true,
                    positionSec = 30.0,
                    durationSec = 120.0,
                    volumePercent = 80
                )
            )
        )
        overlay.updateActions(
            MediaOverlayActions.applyTo(
                OverlayActions(onToggleFullscreen = { fullscreenCount++ }),
                MediaOverlayActions(
                    onPlayPause = { playPauseCount++ },
                    onMuteToggle = { muteCount++ },
                    onSeekToSec = { lastSeekSec = it }
                )
            )
        )

        expect(overlay.inputRouter.handleKeyDown(KeyEvent(key = "Space"), overlay.state, overlay.actions)).toBe(true)
        expect(playPauseCount).toEqual(1)
        expect(overlay.inputRouter.handleKeyDown(KeyEvent(key = "f"), overlay.state, overlay.actions)).toBe(true)
        expect(fullscreenCount).toEqual(1)
        expect(overlay.inputRouter.handleKeyDown(KeyEvent(key = "m"), overlay.state, overlay.actions)).toBe(true)
        expect(muteCount).toEqual(1)
        expect(overlay.inputRouter.handleKeyDown(KeyEvent(key = "ArrowRight"), overlay.state, overlay.actions)).toBe(true)
        expect(lastSeekSec).toEqual(35.0)

        overlay.autoHideController.setPinned("scrubbing", true)
        expect(overlay.autoHideController.isPinned).toBe(true)
        overlay.autoHideController.hideOverlay()
        expect(overlay.autoHideController.isOverlayVisible).toBe(true)

        overlay.autoHideController.setPinned("scrubbing", false)
        expect(overlay.autoHideController.isPinned).toBe(false)
        overlay.autoHideController.hideOverlay(instant = true)
        expect(overlay.autoHideController.isOverlayVisible).toBe(false)

        overlay.dispose()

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

        zeroFadeController.dispose()
        controller.dispose()

    }


    it("testFullscreenEntryAndExitClearNativeTitleBarHoverPinSoOverlayHides", timeoutMs = 10_000L) {

        val window = object : Window(title = "Fullscreen Pin Stage") {
            override val titleCapabilities: TitleCapabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersTranslucentCustomTitleBarBackdrop = true,
                usesNativeClientTitleBarControls = true
            )
        }
        val overlay = Overlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("stage").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        window.setContent(host)

        val bar = overlay.windowTitleBar
        val autoHide = overlay.autoHideController
        expect(bar.getAttribute("data-titlebar-enabled")).toEqual("true")
        expect(bar.getAttribute("data-native-titlebar-controls")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-active")).toEqual("true")

        // Pin via native titlebar hover, then enter & exit fullscreen.
        bar.setNativeTitleBarHoverActive(true)
        expect(autoHide.activePinReasons.contains("native-titlebar-hover")).toBe(true)
        autoHide.hideOverlay(instant = true)
        expect(autoHide.isOverlayVisible).toBe(true)

        window.setFullscreen(true)
        expect(bar.getAttribute("data-titlebar-active")).toEqual("false")
        expect(bar.getAttribute("data-titlebar-enabled")).toEqual("true")
        expect(autoHide.activePinReasons.contains("native-titlebar-hover")).toBe(false)

        // Even if setPinned was re-asserted out-of-band before syncFromWindow completes on exit, unpins cleanly.
        autoHide.setPinned("native-titlebar-hover", true)
        window.setFullscreen(false)
        expect(bar.getAttribute("data-titlebar-active")).toEqual("true")
        expect(autoHide.activePinReasons.contains("native-titlebar-hover")).toBe(false)
        expect(autoHide.isPinned).toBe(false)

        autoHide.hideOverlay(instant = true)
        expect(autoHide.isOverlayVisible).toBe(false)

        window.dispose()
        host.dispose()

    }


    it("testUnpinningInactiveReasonAndClearingEmptyPinsDoNotResetAutoHideTimer", timeoutMs = 10_000L) {

        val hud = Container("hud-layer").apply {
            addClass("overlay-fading-root")
        }
        val controller = AutoHideController(
            spec = AutoHideSpec(delayMs = 3000, fadeInMs = 0, fadeOutMs = 0),
            targetComponent = hud
        )

        controller.showOverlay(scheduleHide = true)
        expect(controller.isOverlayVisible).toBe(true)
        expect(hud.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)

        // Advance 1000ms, then unpin an inactive reason 3 times -> must NOT reset 3000ms countdown
        UiTimerScheduler.advanceTimeBy(1000)
        repeat(3) {
            controller.setPinned("native-titlebar-hover", false)
        }
        expect(controller.isOverlayVisible).toBe(true)
        expect(hud.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)

        UiTimerScheduler.advanceTimeBy(1000)
        expect(controller.isOverlayVisible).toBe(true)

        UiTimerScheduler.advanceTimeBy(1000)
        expect(controller.isOverlayVisible).toBe(false)
        expect(hud.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)

        // Clearing pins when already empty must also NOT reset an active countdown
        controller.showOverlay(scheduleHide = true)
        expect(controller.isOverlayVisible).toBe(true)
        UiTimerScheduler.advanceTimeBy(1500)
        controller.clearAllPins()
        expect(controller.isOverlayVisible).toBe(true)
        UiTimerScheduler.advanceTimeBy(1500)
        expect(controller.isOverlayVisible).toBe(false)
        expect(hud.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)

        // Unpinning an active pin DOES schedule the auto-hide countdown cleanly
        controller.setPinned("native-titlebar-hover", true)
        expect(controller.isOverlayVisible).toBe(true)
        UiTimerScheduler.advanceTimeBy(3000)
        expect(controller.isOverlayVisible).toBe(true)

        controller.setPinned("native-titlebar-hover", false)
        UiTimerScheduler.advanceTimeBy(2999)
        expect(controller.isOverlayVisible).toBe(true)
        UiTimerScheduler.advanceTimeBy(1)
        expect(controller.isOverlayVisible).toBe(false)
        expect(hud.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)

        controller.dispose()

    }


    it("testFullscreenPeriodicStateUpdatesAllowOverlayAutoHideAtDelayMs", timeoutMs = 10_000L) {

        val window = object : Window(title = "Fullscreen Auto-Hide Stage") {
            override val titleCapabilities: TitleCapabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersTranslucentCustomTitleBarBackdrop = true,
                usesNativeClientTitleBarControls = true
            )
        }
        val overlay = Overlay(
            autoHideSpec = AutoHideSpec(delayMs = 3000, fadeInMs = 0, fadeOutMs = 0)
        ).apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("stage").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        window.setContent(host)
        window.setFullscreen(true)

        val autoHide = overlay.autoHideController
        autoHide.showOverlay(scheduleHide = true)
        expect(autoHide.isOverlayVisible).toBe(true)
        expect(overlay.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)

        // Periodic state updates every 1000ms trigger syncWindowTitleBar() -> syncFromWindow(),
        // which must NOT reset the 3000ms auto-hide countdown in fullscreen mode.
        host.updateState {
            val media = MediaOverlayState.from(it)
            MediaOverlayState.applyTo(it, media.copy(positionSec = media.positionSec + 1.0))
        }
        UiTimerScheduler.advanceTimeBy(1000)
        expect(autoHide.isOverlayVisible).toBe(true)
        expect(overlay.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)

        host.updateState {
            val media = MediaOverlayState.from(it)
            MediaOverlayState.applyTo(it, media.copy(positionSec = media.positionSec + 1.0))
        }
        UiTimerScheduler.advanceTimeBy(1000)
        expect(autoHide.isOverlayVisible).toBe(true)
        expect(overlay.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)

        host.updateState {
            val media = MediaOverlayState.from(it)
            MediaOverlayState.applyTo(it, media.copy(positionSec = media.positionSec + 1.0))
        }
        UiTimerScheduler.advanceTimeBy(1000)
        expect(autoHide.isOverlayVisible).toBe(false)
        expect(overlay.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)

        window.dispose()
        host.dispose()

    }


    it("testIsolateInteractiveComponentRecursesIntoCompositeChildrenOnly", timeoutMs = 10_000L) {

        class TestComposite(vararg children: AbstractComponent) : Composite(classPrefix = "test-composite") {
            init {
                for (child in children) {
                    addCompositeChild(child)
                }
            }
        }

        var primaryCount = 0
        var dragCount = 0
        val overlay = Overlay().apply {
            windowDragEnabled = true
            onWindowDragMove = { dragCount++ }
            updateActions(OverlayActions(onPrimaryAction = { primaryCount++ }))
        }

        var leafClickCount = 0
        val leafButton = Button("Leaf").apply {
            onClick = { leafClickCount++ }
        }
        var nestedClickCount = 0
        val nestedButton = Button("Nested").apply {
            onClick = { nestedClickCount++ }
        }
        val innerComposite = TestComposite(nestedButton)
        val outerComposite = TestComposite(leafButton, innerComposite)

        overlay.inputRouter.isolateInteractiveComponent(outerComposite)

        expect(outerComposite.getAttribute("data-overlay-input-isolated")).toEqual("true")
        expect(leafButton.getAttribute("data-overlay-input-isolated")).toEqual("true")
        expect(innerComposite.getAttribute("data-overlay-input-isolated")).toEqual("true")
        expect(nestedButton.getAttribute("data-overlay-input-isolated")).toEqual("true")

        // Non-Composite AbstractContainer children must NOT be recursively isolated.
        val plainContainer = Container("plain-container")
        val plainChild = Button("PlainChild")
        plainContainer.addChild(plainChild)
        overlay.inputRouter.isolateInteractiveComponent(plainContainer)

        expect(plainContainer.getAttribute("data-overlay-input-isolated")).toEqual("true")
        expect(plainChild.getAttribute("data-overlay-input-isolated")).toBeNull()

        // Interacting with Composite's internal children must not trigger stage drag or play/pause.
        leafButton.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        overlay.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
        leafButton.onPointerMove?.invoke(PointerEvent(x = 40f, y = 10f))
        overlay.onPointerMove?.invoke(PointerEvent(x = 40f, y = 10f))
        leafButton.onPointerUp?.invoke(PointerEvent(x = 40f, y = 10f))
        leafButton.onClick?.invoke()
        overlay.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)

        expect(leafClickCount).toEqual(1)
        expect(dragCount).toEqual(0)
        expect(primaryCount).toEqual(0)

        nestedButton.onPointerDown?.invoke(PointerEvent(x = 12f, y = 12f))
        overlay.onPointerDown?.invoke(PointerEvent(x = 12f, y = 12f))
        nestedButton.onPointerMove?.invoke(PointerEvent(x = 50f, y = 12f))
        overlay.onPointerMove?.invoke(PointerEvent(x = 50f, y = 12f))
        nestedButton.onPointerUp?.invoke(PointerEvent(x = 50f, y = 12f))
        nestedButton.onClick?.invoke()
        overlay.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)

        expect(nestedClickCount).toEqual(1)
        expect(dragCount).toEqual(0)
        expect(primaryCount).toEqual(0)

        plainContainer.dispose()
        outerComposite.dispose()
        overlay.dispose()

    }


    it("testStateObserversFacetMergeViewportSurfaceProviderFullscreenListenerAndPresentationMode", timeoutMs = 10_000L) {

        val customFacetKey = object : OverlayFacetKey<String> {
            override fun merge(existing: String, incoming: String): String = "$existing+$incoming"
        }
        val overlay = Overlay().apply {
            updateState(
                MediaOverlayState.applyTo(
                    OverlayState(title = "Base"),
                    MediaOverlayState(positionSec = 12.0, durationSec = 100.0)
                ).withFacet(customFacetKey, "ov")
            )
            updateActions(
                MediaOverlayActions.applyTo(
                    OverlayActions(),
                    MediaOverlayActions(onPause = {})
                )
            )
        }
        val observedTitles = mutableListOf<String>()
        val observerDisp = overlay.addStateObserver { st, _ ->
            observedTitles.add(st.title)
        }

        class ScrollableSurfaceTarget : Container("viewport-surface"), ViewportSurfaceProvider {
            private val listeners = mutableListOf<(Int, Int) -> Unit>()
            override var viewportWidth: Int = 800
                private set
            override var viewportHeight: Int = 580
                private set
            override val viewportExcludesScrollbars: Boolean = true

            override fun addViewportSizeListener(listener: (Int, Int) -> Unit): Disposable {
                listeners.add(listener)
                return object : Disposable {
                    override var isDisposed: Boolean = false
                    override fun dispose() {
                        if (!isDisposed) {
                            isDisposed = true
                            listeners.remove(listener)
                        }
                    }
                }
            }

            fun resizeViewport(w: Int, h: Int) {
                viewportWidth = w
                viewportHeight = h
                listeners.toList().forEach { it(w, h) }
            }
        }

        val viewportTarget = ScrollableSurfaceTarget()
        var stageClicks = 0
        val host = OverlayHostBox(content = viewportTarget).apply {
            state = MediaOverlayState.applyTo(
                OverlayState(title = "Host Title"),
                MediaOverlayState(isPlaying = true)
            ).withFacet(customFacetKey, "host")
            actions = MediaOverlayActions.applyTo(
                OverlayActions(onPrimaryAction = { stageClicks++ }),
                MediaOverlayActions(onPlay = {})
            )
        }
        expect(host.overlayRoot.style.width).toEqual(CssLength.px(800))
        expect(host.overlayRoot.style.height).toEqual(CssLength.px(580))

        host.attachOverlay(overlay)
        expect(overlay.state.title).toEqual("Host Title")
        expect(overlay.state.getFacet(customFacetKey)).toEqual("ov+host")
        expect(MediaOverlayState.from(overlay.state).isPlaying).toBe(true)
        expect(MediaOverlayState.from(overlay.state).positionSec).toEqual(12.0)
        expect(MediaOverlayActions.from(overlay.actions).onPlay).toBeNotNull()
        expect(MediaOverlayState.from(overlay.state).durationSec).toEqual(100.0)
        expect(observedTitles.contains("Host Title")).toBe(true)

        viewportTarget.resizeViewport(960, 520)
        expect(host.overlayRoot.style.width).toEqual(CssLength.px(960))
        expect(host.overlayRoot.style.height).toEqual(CssLength.px(520))
        expect(overlay.targetWidthPx).toEqual(960)
        expect(overlay.targetHeightPx).toEqual(520)

        // Hidden-stage click forwarding onto targetComponent
        viewportTarget.onClick?.invoke()
        UiTimerScheduler.advanceTimeBy(OverlayInputRouter.DEFAULT_CLICK_DEBOUNCE_MS + 10)
        expect(stageClicks).toEqual(1)

        // Fullscreen listener propagation from targetComponent
        viewportTarget.setFullscreen(true)
        expect(overlay.state.isFullscreen).toBe(true)
        viewportTarget.setFullscreen(false)
        expect(overlay.state.isFullscreen).toBe(false)

        // Presentation mode COMPACT_FLOATING suppresses forcedVisibility and NORMAL restores previous
        host.forcedVisibility = true
        host.setAttribute("data-presentation-mode", WindowPresentationMode.COMPACT_FLOATING.name)
        expect(host.forcedVisibility).toEqual(false)
        expect(overlay.forcedVisibility).toEqual(false)
        host.setAttribute("data-presentation-mode", WindowPresentationMode.NORMAL.name)
        expect(host.forcedVisibility).toEqual(true)
        expect(overlay.forcedVisibility).toEqual(true)

        observerDisp.dispose()
        overlay.updateState { it.copy(title = "After Dispose") }
        expect(observedTitles.contains("After Dispose")).toBe(false)

        host.dispose()

    }
}

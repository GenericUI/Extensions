package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val overlayWindowTitleBarSystemStyleSuite: JestSuiteNode = jestSuite("OverlayWindowTitleBarSystemStyleTest") {
    var savedActiveFactory: NativeFactory? = null

    beforeEach {
        savedActiveFactory = GenericUI.activeFactory
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
    }

    afterEach {
        Animator.cancelAllAnimations()
        UiTimerScheduler.clearAllTimers()
        val restored = savedActiveFactory
        if (restored != null) {
            GenericUI.initialize(restored)
        } else {
            GenericUI.activeFactory = null
        }
    }

    it("testMacosBlurVibrancyLeadingTrafficLightsVsWindowsLinuxTrailingStyle", timeoutMs = 10_000L) {
        val macWindow = createOwtTestWindow(
            title = "macOS Video",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersTranslucentCustomTitleBarBackdrop = true
            )
        )
        val macHost = OverlayHostBox(content = Container("mac-video")).apply {
            windowTitleBarEnabled = true
        }
        macWindow.setContent(macHost)

        val macBar = macHost.windowTitleBar
        macHost.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(macBar.isVisible).toBe(true)
        expect(macBar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)
        expect(macBar.hasClass("gui-overlay-titlebar-blurred")).toBe(true)
        expect(macBar.hasClass("gui-overlay-titlebar-dark")).toBe(true)
        expect(macBar.hasClass("gui-overlay-titlebar-leading-placement")).toBe(true)
        expect(macBar.computedStyle?.backdropFilter?.blur).toEqual(CssLength.px(22f))
        expect(macBar.computedStyle?.backdropFilter?.saturate).toEqual(1.4f)
        expect(macBar.computedStyle?.backgroundColor?.a).toEqual(173)
        expect(macBar.titleLabel.computedStyle?.textColor).toEqual(RgbaColor.WHITE)
        expect(macBar.closeButton.getAttribute("data-window-control")).toEqual("close")
        expect(macBar.minimizeButton.getAttribute("data-window-control")).toEqual("minimize")
        expect(macBar.maximizeButton.getAttribute("data-window-control")).toEqual("maximize")
        expect(macBar.controlsContainer.children).toEqual(listOf<Any>(macBar.closeButton, macBar.minimizeButton, macBar.maximizeButton))
        expect(macBar.centerSlot.children.contains(macBar.titleLabel)).toBe(true)
        expect(macBar.titleLabel.text).toEqual("macOS Video")

        val winWindow = createOwtTestWindow(
            title = "Windows Video",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
                prefersTranslucentCustomTitleBarBackdrop = false
            )
        )
        val winHost = OverlayHostBox(content = Container("win-video")).apply {
            windowTitleBarEnabled = true
        }
        winWindow.setContent(winHost)

        val winBar = winHost.windowTitleBar
        winHost.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(winBar.isVisible).toBe(true)
        expect(winBar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.TRAILING)
        expect(winBar.hasClass("gui-overlay-titlebar-blurred")).toBe(false)
        expect(winBar.hasClass("gui-overlay-titlebar-flat")).toBe(true)
        expect(winBar.hasClass("gui-overlay-titlebar-trailing-placement")).toBe(true)
        expect(winBar.computedStyle?.backdropFilter).toEqual(CssFilter.NONE)
        expect(winBar.computedStyle?.backdropFilter?.hasBlur == true).toBe(false)
        expect(winBar.computedStyle?.backdropFilter?.hasActiveEffects == true).toBe(false)
        expect(macBar.computedStyle?.backdropFilter?.hasPixelOps == true).toBe(true)
        expect(winBar.controlsContainer.children).toEqual(listOf<Any>(winBar.minimizeButton, winBar.maximizeButton, winBar.closeButton))
        expect(winBar.leadingSlot.children.contains(winBar.titleLabel)).toBe(true)
        expect(winBar.titleLabel.text).toEqual("Windows Video")

        macWindow.dispose()
        macHost.dispose()
        winWindow.dispose()
        winHost.dispose()
    }

    it("testDefaultTitleBarOverlayAutoHideAndYoutubeTopBarWindowedOffsetSync", timeoutMs = 10_000L) {
        val window = createOwtTestWindow(title = "Stage Window")
        val host = OverlayHostBox(
            content = Container("stage-video").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            }
        ).apply {
            windowTitleBarEnabled = true
        }
        window.setContent(host)

        val sheet = OverlayExtension.defaultStyleSheet()
        host.applyStyleSheet(sheet)

        // DefaultWindowTitleBarOverlay auto-mounts when overlay == null inside unified fading root
        val mountedDefaultOrNull = host.overlayRoot.children.firstOrNull() as? DefaultWindowTitleBarOverlay
        expect(mountedDefaultOrNull != null).toBe(true)
        val mountedDefault = mountedDefaultOrNull!!
        expect(mountedDefault.hasClass("overlay-fading-root")).toBe(true)
        expect(mountedDefault.autoHideController.targetComponent === mountedDefault).toBe(true)
        expect(host.windowTitleBar.parent === mountedDefault).toBe(true)
        expect(host.windowTitleBar.isVisible).toBe(true)
        expect(kotlin.math.abs((mountedDefault.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)

        // Auto-hide toggles .hidden atomically on the unified fading root (no alpha^2 or sticky titlebar)
        mountedDefault.autoHideController.hideOverlay(instant = true)
        expect(mountedDefault.autoHideController.isOverlayVisible).toBe(false)
        expect(mountedDefault.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)
        expect(kotlin.math.abs((mountedDefault.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(mountedDefault.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(kotlin.math.abs((host.windowTitleBar.animatedOpacity) - (1.0f)) <= (0.001f)).toBe(true)
        expect(kotlin.math.abs((host.persistentOverlayRoot.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)

        mountedDefault.autoHideController.notifyUserActivity()
        expect(mountedDefault.autoHideController.isOverlayVisible).toBe(true)
        expect(mountedDefault.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(kotlin.math.abs((mountedDefault.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(mountedDefault.computedStyle?.pointerEventsEnabled).toEqual(true)

        // Attaching YoutubePlayerOverlay embeds BOTH windowTitleBar and HUD controls under ONE fading root,
        // while captions remain un-faded in host.persistentOverlayRoot
        val ytOverlay = YoutubePlayerOverlay()
        host.attachOverlay(ytOverlay)
        ytOverlay.setSubtitleCueText("Captions survive atomic fade")
        host.applyStyleSheet(sheet)
        expect(ytOverlay.hasClass("overlay-fading-root")).toBe(true)
        expect(ytOverlay.autoHideController.targetComponent === ytOverlay).toBe(true)
        expect(ytOverlay.windowTitleBar.parent === ytOverlay).toBe(true)
        expect(ytOverlay.hudControlsContainer.parent === ytOverlay).toBe(true)
        expect(ytOverlay.subtitleBanner.parent === host.persistentOverlayRoot).toBe(true)
        expect(ytOverlay.windowTitleBarEnabled).toBe(true)
        expect(ytOverlay.windowTitleBar.isVisible).toBe(true)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("32")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(32))

        // Atomic hide adds .hidden to ytOverlay only (titlebar & HUD fade together once; persistentOverlayRoot stays opacity 1)
        ytOverlay.hideHud(instant = false)
        expect(ytOverlay.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(true)
        expect(ytOverlay.windowTitleBar.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(ytOverlay.hudControlsContainer.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(host.persistentOverlayRoot.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(kotlin.math.abs((ytOverlay.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(ytOverlay.computedStyle?.cursor).toEqual(CssCursor.NONE)
        expect(kotlin.math.abs((ytOverlay.windowTitleBar.animatedOpacity) - (1.0f)) <= (0.001f)).toBe(true)
        expect(kotlin.math.abs((ytOverlay.hudControlsContainer.animatedOpacity) - (1.0f)) <= (0.001f)).toBe(true)
        expect(kotlin.math.abs((host.persistentOverlayRoot.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(ytOverlay.subtitleBanner.isVisible).toBe(true)

        // Moving pointer over host while .hidden wakes the overlay cleanly
        host.onPointerMove?.invoke(PointerEvent(x = 120f, y = 80f))
        expect(ytOverlay.isHudVisible).toBe(true)
        expect(ytOverlay.hasClass(AutoHideController.HIDDEN_CLASS)).toBe(false)
        expect(kotlin.math.abs((ytOverlay.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)

        // Dynamic title and height updates propagate cleanly
        window.setTitle("Updated Stage Title")
        expect(ytOverlay.windowTitleBar.titleLabel.text).toEqual("Updated Stage Title")
        host.windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true, heightPx = 40)
        expect(ytOverlay.windowTitleBar.effectiveHeightPx).toEqual(40)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("40")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(40))

        // Entering fullscreen hides titlebar and collapses topBar offset to 0px
        window.setFullscreen(true)
        expect(ytOverlay.windowTitleBar.isVisible).toBe(false)
        expect(ytOverlay.windowTitleBar.effectiveHeightPx).toEqual(0)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("0")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(0))

        // Exiting fullscreen restores titlebar and 40px topBar offset
        window.setFullscreen(false)
        expect(ytOverlay.windowTitleBar.isVisible).toBe(true)
        expect(ytOverlay.windowTitleBar.effectiveHeightPx).toEqual(40)
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("40")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.px(40))

        window.dispose()
        host.dispose()
    }

    it("testUnsupportedLinuxWmKeepsOverlayTitleBarInactiveAndCollapsedToZero", timeoutMs = 10_000L) {
        var mutableCaps = TitleCapabilities(
            isSupported = true,
            isTitleBarRequired = true,
            supportsCustomTitleBar = false,
            supportsCustomComponents = false
        )
        val linuxWindow = object : Window(title = "Unsupported Linux WM") {
            override val titleCapabilities: TitleCapabilities
                get() = mutableCaps
        }
        val ytOverlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("linux-video").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = ytOverlay
        )
        linuxWindow.setContent(host)
        ytOverlay.syncWindowTitleBar(linuxWindow)

        val bar = ytOverlay.windowTitleBar
        host.applyStyleSheet(OverlayExtension.defaultStyleSheet())
        expect(bar.isWindowedTitleBarActive).toBe(false)
        expect(bar.isVisible).toBe(false)
        expect(bar.hasClass("gui-overlay-titlebar-inactive")).toBe(true)
        expect(bar.effectiveHeightPx).toEqual(0)
        expect(bar.getAttribute("data-titlebar-active")).toEqual("false")
        expect(bar.getAttribute("data-height-px")).toEqual("0")
        expect(ytOverlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("0")
        expect(ytOverlay.topBar.style.marginTop).toEqual(CssLength.ZERO)

        // Even when HUD wakes on pointer activity, titlebar stays completely inactive & hidden on unsupported WMs
        ytOverlay.autoHideController.notifyUserActivity()
        expect(bar.isWindowedTitleBarActive).toBe(false)
        expect(bar.isVisible).toBe(false)
        expect(bar.hasClass("gui-overlay-titlebar-inactive")).toBe(true)
        expect(bar.effectiveHeightPx).toEqual(0)
        expect(kotlin.math.abs((bar.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(bar.computedStyle?.pointerEventsEnabled).toEqual(false)

        // When capabilities allow custom titlebar + embedded components, titlebar activates dynamically;
        // when custom components become unsupported again, syncIfWindowStateChanged collapses it back.
        mutableCaps = TitleCapabilities(
            isSupported = true,
            isTitleBarRequired = true,
            supportsCustomTitleBar = true,
            supportsCustomComponents = true
        )
        expect(bar.isWindowedTitleBarActive).toBe(true)
        expect(bar.isVisible).toBe(true)
        expect(bar.effectiveHeightPx).toEqual(32)

        mutableCaps = TitleCapabilities(
            isSupported = true,
            isTitleBarRequired = true,
            supportsCustomTitleBar = true,
            supportsCustomComponents = false
        )
        expect(bar.isWindowedTitleBarActive).toBe(false)
        expect(bar.isVisible).toBe(false)
        expect(bar.effectiveHeightPx).toEqual(0)

        linuxWindow.dispose()
        host.dispose()
    }

    it("testTitleBarThemesAutoDarkLightCaptionControlAttributesAndClickDragIsolation", timeoutMs = 10_000L) {
        val savedOverride = SystemThemeDetector.overrideDetectedTheme
        var systemMoveCount = 0
        var stageClickCount = 0
        val macWindow = createOwtTestWindow(
            title = "Themeable Overlay",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersTranslucentCustomTitleBarBackdrop = true
            ),
            onSystemMove = { systemMoveCount++ }
        )
        val lightSurface = Container("light-stage").apply {
            style.backgroundColor = RgbaColor(250, 250, 252, 255)
        }
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarConfig = OverlayWindowTitleBarConfig(
                enabled = true,
                themeMode = ThemeMode.AUTO
            )
            updateActions(
                MediaOverlayActions.applyTo(
                    OverlayActions(),
                    MediaOverlayActions(onPlayPause = { stageClickCount++ })
                )
            )
        }
        val host = OverlayHostBox(
            content = lightSurface,
            initialOverlay = overlay
        )
        macWindow.setContent(host)
        overlay.syncWindowTitleBar(macWindow)

        try {
            val sheet = OverlayExtension.defaultStyleSheet()
            host.applyStyleSheet(sheet)
            val bar = overlay.windowTitleBar
            expect(bar.getAttribute("data-titlebar-theme")).toEqual("auto")
            expect(bar.getAttribute("data-titlebar-effective-theme")).toEqual("light")
            expect(bar.hasClass("gui-overlay-titlebar-light")).toBe(true)
            expect(bar.hasClass("gui-overlay-titlebar-dark")).toBe(false)
            expect((bar.computedStyle?.backgroundColor?.r ?: 0) >= 200).toBe(true)
            expect((bar.titleLabel.computedStyle?.textColor?.r ?: 255) < 60).toBe(true)
            expect(bar.closeButton.getAttribute("data-window-control")).toEqual("close")
            expect(bar.minimizeButton.getAttribute("data-window-control")).toEqual("minimize")
            expect(bar.maximizeButton.getAttribute("data-window-control")).toEqual("maximize")

            // Switching explicitly to ThemeMode.DARK applies white title + dark translucent vibrancy CSS classes
            overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(
                enabled = true,
                themeMode = ThemeMode.DARK
            )
            expect(bar.getAttribute("data-titlebar-theme")).toEqual("dark")
            expect(bar.getAttribute("data-titlebar-effective-theme")).toEqual("dark")
            expect(bar.hasClass("gui-overlay-titlebar-dark")).toBe(true)
            expect((bar.computedStyle?.backgroundColor?.r ?: 255) < 60).toBe(true)
            expect(bar.titleLabel.computedStyle?.textColor).toEqual(RgbaColor.WHITE)

            // Switching explicitly to ThemeMode.LIGHT switches back to light fill + dark title via CSS classes
            overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(
                enabled = true,
                themeMode = ThemeMode.LIGHT
            )
            expect(bar.getAttribute("data-titlebar-theme")).toEqual("light")
            expect(bar.getAttribute("data-titlebar-effective-theme")).toEqual("light")
            expect(bar.hasClass("gui-overlay-titlebar-light")).toBe(true)
            expect((bar.computedStyle?.backgroundColor?.r ?: 0) >= 200).toBe(true)
            expect((bar.titleLabel.computedStyle?.textColor?.r ?: 255) < 60).toBe(true)

            // Clicking or double-clicking a caption button must not trigger window drag or stage click
            bar.minimizeButton.onPointerDown?.invoke(PointerEvent(x = 4f, y = 4f))
            bar.onPointerDown?.invoke(PointerEvent(x = 4f, y = 4f))
            bar.onPointerMove?.invoke(PointerEvent(x = 24f, y = 4f))
            bar.minimizeButton.onPointerUp?.invoke(PointerEvent(x = 4f, y = 4f))
            bar.minimizeButton.onClick?.invoke()
            bar.minimizeButton.onDoubleClick?.invoke()
            UiTimerScheduler.advanceTimeBy(300)
            expect(systemMoveCount).toEqual(0)
            expect(stageClickCount).toEqual(0)
        } finally {
            SystemThemeDetector.overrideDetectedTheme = savedOverride
            macWindow.dispose()
            host.dispose()
        }
    }

    it("testTrailingToLeadingTransitionAfterAttachWindowResolvesTrafficLightsGroupHoverUnfocusedAndCentering", timeoutMs = 10_000L) {
        val sheet = OverlayExtension.defaultStyleSheet()
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("stage-video").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        val bar = overlay.windowTitleBar

        // Apply stylesheet while detached -> starts in TRAILING placement with 36x31 desktop buttons
        host.applyStyleSheet(sheet)
        expect(bar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.TRAILING)
        expect(bar.hasClass("gui-overlay-titlebar-trailing-placement")).toBe(true)
        expect(bar.closeButton.computedStyle?.width).toEqual(CssLength.px(36))
        expect(bar.closeButton.computedStyle?.height).toEqual(CssLength.px(31))
        expect(bar.closeButton.text).toEqual("✕")
        expect(bar.minimizeButton.text).toEqual("—")
        expect(bar.maximizeButton.text).toEqual("□")

        // Attach macOS-capable window and focus it (preserving existing setOnWindowFocusChanged listener)
        val windowFocusLog = mutableListOf<Boolean>()
        val macWindow = createOwtTestWindow(
            title = "macOS Vibrancy Stage",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
                prefersTranslucentCustomTitleBarBackdrop = true
            )
        )
        macWindow.setOnWindowFocusChanged { focused ->
            windowFocusLog.add(focused)
        }
        macWindow.setContent(host)
        macWindow.dispatchWindowFocusChanged(true)
        expect(bar.isWindowedTitleBarActive).toBe(true)
        expect(windowFocusLog).toEqual(listOf(true))

        // Transition TRAILING -> LEADING must re-cascade to 12x12 circular traffic lights (never stale 36x31)
        expect(bar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)
        expect(bar.hasClass("gui-overlay-titlebar-leading-placement")).toBe(true)
        expect(bar.hasClass("gui-overlay-titlebar-trailing-placement")).toBe(false)
        expect(bar.hasClass("gui-overlay-titlebar-blurred")).toBe(true)
        expect(bar.hasClass("gui-overlay-titlebar-flat")).toBe(false)
        expect(bar.hasClass("gui-overlay-titlebar-unfocused")).toBe(false)

        // blur(22px) saturate(1.4) + macOS dark frosted-glass fill
        val bf = bar.computedStyle?.backdropFilter
        expect(bf).toEqual(CssFilter(blur = CssLength.px(22f), saturate = 1.4f))
        expect(bf?.hasPixelOps == true).toBe(true)
        expect(bar.computedStyle?.backgroundColor).toEqual(RgbaColor(16, 18, 24, 173))
        expect(bar.computedStyle?.borderBottomWidth).toEqual(CssLength.px(1))
        expect(bar.computedStyle?.borderBottomColor).toEqual(RgbaColor(255, 255, 255, 51))

        // True full-width centering with non-blocking center slot & raised leading/trailing slots
        expect(bar.computedStyle?.position in setOf(CssPosition.RELATIVE, CssPosition.ABSOLUTE)).toBe(true)
        expect(bar.leadingSlot.computedStyle?.position).toEqual(CssPosition.RELATIVE)
        expect(bar.leadingSlot.computedStyle?.zIndex).toEqual(2)
        expect(bar.trailingSlot.computedStyle?.position).toEqual(CssPosition.RELATIVE)
        expect(bar.trailingSlot.computedStyle?.zIndex).toEqual(2)
        expect(bar.centerSlot.computedStyle?.position).toEqual(CssPosition.ABSOLUTE)
        expect(bar.centerSlot.computedStyle?.width).toEqual(CssLength.percent(100))
        expect(bar.centerSlot.computedStyle?.height).toEqual(CssLength.percent(100))
        expect(bar.centerSlot.computedStyle?.zIndex).toEqual(1)
        expect(bar.centerSlot.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(bar.titleLabel.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(bar.centerSlot.children.contains(bar.titleLabel)).toBe(true)
        expect(bar.titleLabel.text).toEqual("macOS Vibrancy Stage")

        for (btn in listOf(bar.closeButton, bar.minimizeButton, bar.maximizeButton)) {
            expect(btn.computedStyle?.width).toEqual(CssLength.px(12))
            expect(btn.computedStyle?.height).toEqual(CssLength.px(12))
            expect(btn.computedStyle?.borderRadius).toEqual(com.nexustools.genericui.style.css.CssCornerRadii.px(6))
            expect(btn.computedStyle?.fontSize).toEqual(CssLength.px(9))
            expect(btn.computedStyle?.fontWeightNumeric).toEqual(700)
            expect(btn.computedStyle?.lineHeight).toEqual(CssLength.px(12f))
            expect(btn.text).toEqual("")
        }
        expect(bar.closeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(255, 95, 87, 255))
        expect(bar.minimizeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(254, 188, 46, 255))
        expect(bar.maximizeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(40, 200, 64, 255))

        // Group hover reveals contrasting glyphs on all 3 circles simultaneously
        bar.closeButton.dispatchPointerEnter(PointerEvent(x = 6f, y = 6f))
        expect(bar.controlsContainer.hasClass("gui-overlay-titlebar-controls-hovered")).toBe(true)
        expect(bar.closeButton.text).toEqual("×")
        expect(bar.minimizeButton.text).toEqual("–")
        expect(bar.maximizeButton.text).toEqual("+")
        expect(bar.closeButton.computedStyle?.textColor).toEqual(RgbaColor(77, 0, 0, 209))
        expect(bar.minimizeButton.computedStyle?.textColor).toEqual(RgbaColor(153, 87, 0, 217))
        expect(bar.maximizeButton.computedStyle?.textColor).toEqual(RgbaColor(0, 101, 0, 217))

        bar.closeButton.dispatchPointerLeave(PointerEvent(x = 6f, y = 6f))
        expect(bar.controlsContainer.hasClass("gui-overlay-titlebar-controls-hovered")).toBe(false)
        expect(bar.closeButton.text).toEqual("")
        expect(bar.minimizeButton.text).toEqual("")
        expect(bar.maximizeButton.text).toEqual("")

        // Unfocused dimming in dark theme, restored on hover, and returning to dimmed on leave
        macWindow.dispatchWindowFocusChanged(false)
        expect(windowFocusLog).toEqual(listOf(true, false))
        expect(bar.hasClass("gui-overlay-titlebar-unfocused")).toBe(true)
        for (btn in listOf(bar.closeButton, bar.minimizeButton, bar.maximizeButton)) {
            expect(btn.computedStyle?.backgroundColor).toEqual(RgbaColor(255, 255, 255, 56))
        }
        bar.controlsContainer.dispatchPointerEnter(PointerEvent(x = 12f, y = 6f))
        expect(bar.controlsContainer.hasClass("gui-overlay-titlebar-controls-hovered")).toBe(true)
        expect(bar.closeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(255, 95, 87, 255))
        expect(bar.minimizeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(254, 188, 46, 255))
        expect(bar.maximizeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(40, 200, 64, 255))
        expect(bar.closeButton.text).toEqual("×")
        expect(bar.minimizeButton.text).toEqual("–")
        expect(bar.maximizeButton.text).toEqual("+")
        bar.controlsContainer.dispatchPointerLeave(PointerEvent(x = 12f, y = 6f))
        expect(bar.closeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(255, 255, 255, 56))

        // Light theme unfocused dimming + translucent light frosted-glass fill
        overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true, themeMode = ThemeMode.LIGHT)
        expect(bar.computedStyle?.backgroundColor).toEqual(RgbaColor(244, 246, 250, 184))
        expect(bar.computedStyle?.borderBottomColor).toEqual(RgbaColor(0, 0, 0, 36))
        expect(bar.computedStyle?.backdropFilter).toEqual(CssFilter(blur = CssLength.px(22f), saturate = 1.4f))
        for (btn in listOf(bar.closeButton, bar.minimizeButton, bar.maximizeButton)) {
            expect(btn.computedStyle?.backgroundColor).toEqual(RgbaColor(0, 0, 0, 41))
        }

        // Refocusing restores full traffic-light colors; switching to flat TRAILING window resolves backdrop-filter: none
        macWindow.dispatchWindowFocusChanged(true)
        expect(bar.hasClass("gui-overlay-titlebar-unfocused")).toBe(false)
        expect(bar.closeButton.computedStyle?.backgroundColor).toEqual(RgbaColor(255, 95, 87, 255))

        val flatWindow = createOwtTestWindow(
            title = "Flat Desktop Stage",
            capabilities = TitleCapabilities(
                isTitleBarRequired = true,
                defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
                prefersTranslucentCustomTitleBarBackdrop = false
            )
        )
        bar.bindWindow(flatWindow)
        expect(bar.resolvedControlsPlacement).toEqual(TitleBarControlsPlacement.TRAILING)
        expect(bar.hasClass("gui-overlay-titlebar-flat")).toBe(true)
        expect(bar.hasClass("gui-overlay-titlebar-blurred")).toBe(false)
        expect(bar.computedStyle?.backdropFilter).toEqual(CssFilter.NONE)
        expect(bar.computedStyle?.backgroundColor).toEqual(RgbaColor(244, 246, 250, 204))
        expect(bar.closeButton.computedStyle?.width).toEqual(CssLength.px(36))
        expect(bar.closeButton.computedStyle?.height).toEqual(CssLength.px(31))
        expect(bar.closeButton.text).toEqual("✕")

        overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(enabled = true, themeMode = ThemeMode.DARK)
        expect(bar.computedStyle?.backgroundColor).toEqual(RgbaColor(16, 18, 24, 199))
        expect(bar.computedStyle?.backdropFilter).toEqual(CssFilter.NONE)

        expect(OverlayWindowTitleBar.MACOS_BAR_BACKGROUND.a).toEqual(173)
        expect(OverlayWindowTitleBar.TRANSLUCENT_DARK_BACKGROUND.a).toEqual(199)
        expect(OverlayWindowTitleBar.LIGHT_BLUR_BAR_BACKGROUND.a).toEqual(184)
        expect(OverlayWindowTitleBar.TRANSLUCENT_LIGHT_BACKGROUND.a).toEqual(204)

        flatWindow.dispose()
        macWindow.dispose()
        host.dispose()
    }

    it("testNativeOverlayTitleBarControlsHideEmulatedChromeAndUse28PxHeight", timeoutMs = 10_000L) {
        var mutableCaps = TitleCapabilities(
            isTitleBarRequired = true,
            defaultControlsPlacement = TitleBarControlsPlacement.LEADING,
            prefersTranslucentCustomTitleBarBackdrop = true,
            usesNativeClientTitleBarControls = true
        )
        val macWindow = object : Window(title = "Native Chrome Stage") {
            override val titleCapabilities: TitleCapabilities
                get() = mutableCaps
        }
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        val host = OverlayHostBox(
            content = Container("native-stage").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            },
            initialOverlay = overlay
        )
        macWindow.setContent(host)
        host.applyStyleSheet(OverlayExtension.defaultStyleSheet())

        val bar = overlay.windowTitleBar
        expect(bar.isWindowedTitleBarActive).toBe(true)
        expect(bar.isVisible).toBe(true)
        expect(bar.hasClass("gui-overlay-titlebar-native-controls")).toBe(true)
        expect(bar.getAttribute("data-native-titlebar-controls")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-show-close")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-show-minimize")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-show-maximize")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-show-title")).toEqual("true")
        expect(bar.getAttribute("data-titlebar-title")).toEqual("Native Chrome Stage")

        // GenericUI emulated controls are hidden while native host controls render; titleLabel remains visible when usesNativeClientTitleBarTitle == false
        expect(bar.controlsContainer.isVisible).toBe(false)
        expect(bar.closeButton.isVisible).toBe(false)
        expect(bar.minimizeButton.isVisible).toBe(false)
        expect(bar.maximizeButton.isVisible).toBe(false)
        expect(bar.titleLabel.isVisible).toBe(true)

        // Default height adopts native 28px metrics (and topBar offset matches 28px)
        expect(bar.effectiveHeightPx).toEqual(28)
        expect(bar.getAttribute("data-height-px")).toEqual("28")
        expect(bar.computedStyle?.height).toEqual(CssLength.px(28))
        expect(overlay.topBar.getAttribute("data-titlebar-offset-px")).toEqual("28")

        // Updating title/button config updates published native-host attributes cleanly
        overlay.windowTitleBarConfig = OverlayWindowTitleBarConfig(
            enabled = true,
            showMaximizeButton = false,
            title = "Custom Native Title"
        )
        expect(bar.getAttribute("data-titlebar-show-maximize")).toEqual("false")
        expect(bar.getAttribute("data-titlebar-title")).toEqual("Custom Native Title")
        expect(bar.titleLabel.isVisible).toBe(true)
        expect(bar.controlsContainer.isVisible).toBe(false)

        // Switching back to emulated controls restores GenericUI buttons, titleLabel, and 32px height
        mutableCaps = TitleCapabilities(
            isTitleBarRequired = true,
            defaultControlsPlacement = TitleBarControlsPlacement.TRAILING,
            prefersTranslucentCustomTitleBarBackdrop = false,
            usesNativeClientTitleBarControls = false
        )
        expect(bar.isWindowedTitleBarActive).toBe(true)
        expect(bar.hasClass("gui-overlay-titlebar-native-controls")).toBe(false)
        expect(bar.getAttribute("data-native-titlebar-controls")).toEqual("false")
        expect(bar.controlsContainer.isVisible).toBe(true)
        expect(bar.closeButton.isVisible).toBe(true)
        expect(bar.minimizeButton.isVisible).toBe(true)
        expect(bar.maximizeButton.isVisible).toBe(false)
        expect(bar.titleLabel.isVisible).toBe(true)
        expect(bar.effectiveHeightPx).toEqual(32)
        expect(bar.getAttribute("data-height-px")).toEqual("32")

        macWindow.dispose()
        host.dispose()
    }
}

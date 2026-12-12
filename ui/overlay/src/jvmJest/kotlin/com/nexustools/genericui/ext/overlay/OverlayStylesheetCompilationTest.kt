package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.ext.overlay.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.StyleSheetRegistry
import com.nexustools.genericui.style.sass.SassCompiler
import java.io.File
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val overlayStylesheetCompilationSuite: JestSuiteNode = jestSuite("OverlayStylesheetCompilationTest") {

    it("testOverlayStyleScssAndRawThemeScssCompileCleanlyAndIsolateThemeTokens", timeoutMs = 10_000L) {

        // 1. Precompiled defaultStyleSheet() is automatically registered without test-time SCSS hacks and exposes @keyframes
        val defaultSheet = OverlayExtension.defaultStyleSheet()
        expect(defaultSheet.rules.isNotEmpty()).toBe(true)
        expect(StyleSheetRegistry.resolveByResourceId(R.style.style)).toBeNotNull()
        expect(defaultSheet.keyframes.containsKey("overlayFadeIn")).toBe(true)
        expect(defaultSheet.keyframes.containsKey("overlayFadeOut")).toBe(true)

        val styleFile = sequenceOf(
            File("src/commonMain/resources/styles/style.scss"),
            File("extensions/ui/overlay/src/commonMain/resources/styles/style.scss")
        ).firstOrNull { it.isFile }
        expect(styleFile).toBeNotNull(); if (styleFile == null) throw AssertionError("Expected styleFile to be non-null")
        val styleScss = styleFile.readText(Charsets.UTF_8)
        expect(styleScss.contains("\$primary")).toBe(false)
        expect(styleScss.contains("\$accent")).toBe(false)
        val compiledStyleCss = SassCompiler.compileToCss(styleScss)
        expect(compiledStyleCss.contains(".gui-overlay-host.gui-overlay-cursor-hidden")).toBe(true)
        expect(compiledStyleCss.contains(".gui-overlay-host-target-cursor-hidden")).toBe(true)
        expect(compiledStyleCss.contains(".gui-overlay-titlebar-native-controls")).toBe(true)
        expect(compiledStyleCss.contains("blur(22px) saturate(1.4)")).toBe(true)
        expect(compiledStyleCss.contains("cursor: none")).toBe(true)

        // 2. Raw consumer theme.scss template exists uncompiled and compiles against consumer $primary/$accent
        val themeFile = sequenceOf(
            File("src/commonMain/resources/styles/theme.scss"),
            File("extensions/ui/overlay/src/commonMain/resources/styles/theme.scss")
        ).firstOrNull { it.isFile }
        expect(themeFile).toBeNotNull(); if (themeFile == null) throw AssertionError("Expected themeFile to be non-null")
        val rawThemeScss = themeFile.readText(Charsets.UTF_8)
        expect(rawThemeScss.contains("\$primary")).toBe(true)
        expect(rawThemeScss.contains("\$accent")).toBe(true)
        expect(rawThemeScss.contains("!default")).toBe(true)

        val consumerScss = """
            ${'$'}primary: #ff3366;
            ${'$'}accent: #22d3ee;
            $rawThemeScss
        """.trimIndent()
        val compiledCss = SassCompiler.compileToCss(consumerScss)
        expect(compiledCss.contains("\$accent")).toBe(false)
        expect(compiledCss.contains("\$primary")).toBe(false)

        val compiledThemeSheet = SassCompiler.compileToStyleSheet(consumerScss)
        expect(compiledThemeSheet.rules.isNotEmpty()).toBe(true)

        val testBtn = OverlayControlButton(variant = OverlayButtonVariant.CIRCLE_PILL)
        testBtn.applyStyleSheet(compiledThemeSheet)
        expect(compiledCss.contains("rgba(#22d3ee, 0.27)")).toBe(true)
        expect(compiledCss.contains("rgba(#ff3366, 0.40)")).toBe(true)
        expect(testBtn.computedStyle?.activeStyle?.borderColor).toEqual(RgbaColor(34, 211, 238, 255))
        expect(testBtn.computedStyle?.hoverStyle?.textColor).toEqual(RgbaColor(255, 255, 255, 255))

        val badge = OverlayControlButtons.createOutlinedBadge("4K").apply {
            addClass("active")
            applyStyleSheet(compiledThemeSheet)
        }
        expect(badge.computedStyle?.borderColor).toEqual(RgbaColor(34, 211, 238, 255))
        expect(badge.computedStyle?.textColor).toEqual(RgbaColor(34, 211, 238, 255))

    }


    it("testAtomicHiddenFadeBetweenEmbeddedTitleBarControlsAndPersistentRoot", timeoutMs = 10_000L) {

        val host = OverlayHostBox(
            content = Container("cinema-stage").apply {
                style.width = CssLength.px(1280)
                style.height = CssLength.px(720)
            }
        )
        val overlay = YoutubePlayerOverlay().apply {
            windowTitleBarEnabled = true
        }
        host.attachOverlay(overlay)
        overlay.setSubtitleCueText("Dialogue cue")
        overlay.setLoadingState(true)
        host.applyStyleSheet(OverlayExtension.defaultStyleSheet())

        expect(overlay.autoHideController.targetComponent === overlay).toBe(true)
        expect(overlay.windowTitleBar.parent === overlay).toBe(true)
        expect(overlay.hudControlsContainer.parent === overlay).toBe(true)
        expect(overlay.subtitleBanner.parent === host.persistentOverlayRoot).toBe(true)
        expect(overlay.loadingSpinner.parent === host.persistentOverlayRoot).toBe(true)

        overlay.autoHideController.hideOverlay(instant = false)
        expect(overlay.hasClass("hidden")).toBe(true)
        expect(overlay.windowTitleBar.hasClass("hidden")).toBe(false)
        expect(overlay.hudControlsContainer.hasClass("hidden")).toBe(false)
        expect(host.persistentOverlayRoot.hasClass("hidden")).toBe(false)
        expect(overlay.windowTitleBar.style.opacity).toBeNull()
        expect(overlay.hudControlsContainer.style.opacity).toBeNull()
        expect(kotlin.math.abs((overlay.computedStyle?.opacity ?: -1f) - (0.0f)) <= (0.001f)).toBe(true)
        expect(overlay.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(overlay.computedStyle?.cursor).toEqual(CssCursor.NONE)
        expect(kotlin.math.abs((host.persistentOverlayRoot.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(kotlin.math.abs((overlay.hudControlsContainer.computedStyle?.opacity ?: 1.0f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(overlay.subtitleBanner.isVisible).toBe(true)
        expect(overlay.loadingSpinner.isVisible).toBe(true)

        overlay.autoHideController.showOverlay(scheduleHide = false)
        expect(overlay.hasClass("hidden")).toBe(false)
        expect(kotlin.math.abs((overlay.computedStyle?.opacity ?: -1f) - (1.0f)) <= (0.001f)).toBe(true)
        expect(overlay.computedStyle?.pointerEventsEnabled).toEqual(true)
        expect(overlay.subtitleBanner.parent === host.persistentOverlayRoot).toBe(true)

        host.dispose()

    }


    it("testOverlayHostPropagatesAndRestoresCursorHiddenClasses", timeoutMs = 10_000L) {

        val initialTarget = Container("cinema-stage").apply {
            style.width = CssLength.px(1280)
            style.height = CssLength.px(720)
        }
        val host = OverlayHostBox(content = initialTarget)
        val overlay = YoutubePlayerOverlay()
        host.attachOverlay(overlay)
        host.applyStyleSheet(OverlayExtension.defaultStyleSheet())

        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(initialTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(false)
        expect(initialTarget.computedStyle?.cursor).toBeNull()

        // Hiding with hideCursorWhenOverlayHidden = true hides cursor across host, root, and target
        // even though .overlay-fading-root.hidden sets pointer-events: none.
        overlay.autoHideController.hideOverlay(instant = true)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(true)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(true)
        expect(initialTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(true)
        expect(overlay.computedStyle?.pointerEventsEnabled).toEqual(false)
        expect(host.computedStyle?.cursor).toEqual(CssCursor.NONE)
        expect(host.overlayRoot.computedStyle?.cursor).toEqual(CssCursor.NONE)
        expect(initialTarget.computedStyle?.cursor).toEqual(CssCursor.NONE)

        // Swapping target while hidden clears old target and applies class to new target.
        val swappedTarget = Container("cinema-stage-next").apply {
            style.width = CssLength.px(1280)
            style.height = CssLength.px(720)
        }
        host.setContent(swappedTarget)
        expect(initialTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(false)
        expect(swappedTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(true)
        expect(swappedTarget.computedStyle?.cursor).toEqual(CssCursor.NONE)

        // Showing overlay removes cursor-hidden classes and restores cursor.
        overlay.autoHideController.showOverlay(scheduleHide = false)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(swappedTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(false)
        expect(swappedTarget.computedStyle?.cursor).toBeNull()

        // When hideCursorWhenOverlayHidden = false, hiding does NOT add cursor-hidden classes.
        overlay.autoHideController.spec = AutoHideSpec(hideCursorWhenOverlayHidden = false)
        overlay.autoHideController.hideOverlay(instant = true)
        expect(overlay.hasClass(AutoHideController.KEEP_CURSOR_CLASS)).toBe(true)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(swappedTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(false)
        expect(swappedTarget.computedStyle?.cursor).toBeNull()

        // When KEEP_CURSOR_CLASS is present on an attached hidden overlay, cursor-hidden classes stay absent.
        val keepCursorOverlay = YoutubePlayerOverlay().apply {
            autoHideController.hideOverlay(instant = true)
            addClass(AutoHideController.KEEP_CURSOR_CLASS)
        }
        host.attachOverlay(keepCursorOverlay)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(swappedTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(false)
        expect(swappedTarget.computedStyle?.cursor).toBeNull()

        // Detaching or locking hidden (forcedVisibility = false) clears cursor-hidden classes.
        val hideCursorOverlay = YoutubePlayerOverlay()
        host.attachOverlay(hideCursorOverlay)
        hideCursorOverlay.autoHideController.hideOverlay(instant = true)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(true)
        host.forcedVisibility = false
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(swappedTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(false)

        host.forcedVisibility = null
        hideCursorOverlay.autoHideController.hideOverlay(instant = true)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(true)
        host.detachOverlay()
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(swappedTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(false)

        host.dispose()

    }


    it("testCenterFrostedButtonsResolveTranslucentBackdropAndDarkThemeKeepsWhiteIconsWithoutPillOutline", timeoutMs = 10_000L) {

        val defaultSheet = OverlayExtension.defaultStyleSheet()
        expect(defaultSheet.rules.isNotEmpty()).toBe(true)

        val styleFile = sequenceOf(
            File("src/commonMain/resources/styles/style.scss"),
            File("extensions/ui/overlay/src/commonMain/resources/styles/style.scss")
        ).firstOrNull { it.isFile }
        expect(styleFile).toBeNotNull(); if (styleFile == null) throw AssertionError("Expected styleFile to be non-null")
        val styleScss = styleFile.readText(Charsets.UTF_8)
        val compiledWebCss = CssStyleSheet.parse(SassCompiler.compileToCss(styleScss)).toBackendCss(
            com.nexustools.genericui.enums.system.BackendTarget.Web
        )
        // Chromium Backdrop Root regression guard: fading root must not use forwards opacity animation
        expect(compiledWebCss.contains("animation: overlayFadeIn")).toBe(false)
        // Web frosted rule must emit both backdrop-filter and -webkit-backdrop-filter
        expect(compiledWebCss.contains("backdrop-filter: blur(16px) saturate(1.25)")).toBe(true)
        expect(compiledWebCss.contains("-webkit-backdrop-filter: blur(16px) saturate(1.25)")).toBe(true)
        // Focus ring regression guard: outer outline must not match .player-pill-inner-btn
        expect(compiledWebCss.contains(".player-btn:not(.player-pill-inner-btn):focus-visible:not(:disabled)")).toBe(true)
        expect(compiledWebCss.contains("box-shadow: none")).toBe(true)

        val host = OverlayHostBox(
            content = Container("stage").apply {
                style.width = CssLength.px(412)
                style.height = CssLength.px(232)
            }
        )
        val overlay = YoutubePlayerOverlay(
            config = YoutubeOverlayConfig(
                showCenterTransport = true,
                showCenterPlayPause = true,
                showCenterRewindFastForward = true
            )
        )
        host.attachOverlay(overlay)
        overlay.applyResponsiveLayoutMode(HybridOverlayLayoutMode.SMALL_MOBILE_PORTRAIT)
        host.applyStyleSheet(defaultSheet)

        for (btn in listOf(
            overlay.centerRewindButton,
            overlay.centerPlayPauseButton,
            overlay.centerFastForwardButton
        )) {
            expect(btn.hasClass("player-btn-frosted")).toBe(true)
            expect(btn.getAttribute("data-frosted")).toEqual("true")
            expect(btn.getAttribute("backdrop-filter")?.contains("blur(16px)") == true).toBe(true)
            val bg = btn.computedStyle?.backgroundColor
            expect(bg != null && bg.a > 0).toBe(true)
            val borderCol = btn.computedStyle?.borderColor
            expect(borderCol != null && borderCol.a > 0).toBe(true)
            val radius = btn.computedStyle?.borderRadius?.topLeft?.resolvePx() ?: 0f
            expect(radius >= 20f).toBe(true)
            val backdrop = btn.computedStyle?.backdropFilter
            expect(backdrop != null && backdrop.hasBlur).toBe(true)
        }

        // Dark theme contrast & pill focus regression guard
        val themeFile = sequenceOf(
            File("src/commonMain/resources/styles/theme.scss"),
            File("extensions/ui/overlay/src/commonMain/resources/styles/theme.scss")
        ).firstOrNull { it.isFile }
        expect(themeFile).toBeNotNull(); if (themeFile == null) throw AssertionError("Expected themeFile to be non-null")
        val rawThemeScss = themeFile.readText(Charsets.UTF_8)
        val darkConsumerScss = """
            ${'$'}primary: #FF7E96;
            ${'$'}accent: #FF99AC;
            ${'$'}on-primary: #121212;
            $rawThemeScss
        """.trimIndent()
        val darkCompiledCss = SassCompiler.compileToCss(darkConsumerScss)
        val darkThemeSheet = SassCompiler.compileToStyleSheet(darkConsumerScss)
        expect(darkCompiledCss.contains(".player-btn:not(.player-pill-inner-btn):focus-visible:not(:disabled)")).toBe(true)

        val circleBtn = OverlayControlButton(variant = OverlayButtonVariant.CIRCLE_PILL)
        circleBtn.applyStyleSheet(darkThemeSheet)
        expect(circleBtn.computedStyle?.hoverStyle?.textColor).toEqual(RgbaColor(255, 255, 255, 255))
        expect(circleBtn.computedStyle?.focusStyle?.textColor).toEqual(RgbaColor(255, 255, 255, 255))
        val circleFocusShadow = circleBtn.computedStyle?.focusStyle?.boxShadow
        expect(circleFocusShadow == null || circleFocusShadow.isNone || circleFocusShadow.shadows.isEmpty()).toBe(true)

        val innerBtn = OverlayControlButton(variant = OverlayButtonVariant.INNER_PILL)
        innerBtn.applyStyleSheet(darkThemeSheet)
        expect(innerBtn.computedStyle?.hoverStyle?.textColor).toEqual(RgbaColor(255, 255, 255, 255))
        expect(innerBtn.computedStyle?.focusStyle?.textColor).toEqual(RgbaColor(255, 255, 255, 255))
        val innerFocusOutline = innerBtn.computedStyle?.focusStyle?.outlineStyle
        expect(innerFocusOutline == null || innerFocusOutline == com.nexustools.genericui.enums.css.CssBorderStyle.NONE).toBe(true)
        expect(innerBtn.computedStyle?.focusStyle?.boxShadow?.shadows?.firstOrNull()?.inset).toBe(true)

        // Verify .overlay-fading-root.overlay-instant-fade.hidden compiles 0ms transitionDuration & resolves empty transitions
        overlay.autoHideController.hideOverlay(instant = false)
        val fadeOutSpecs = overlay.computedStyle?.resolveEffectiveTransitions().orEmpty()
        expect(fadeOutSpecs.any { it.matches("opacity") && it.durationMs >= 200f }).toBe(true)

        overlay.autoHideController.hideOverlay(instant = true)
        expect(overlay.hasClass("overlay-instant-fade")).toBe(true)
        expect(overlay.hasClass("hidden")).toBe(true)
        expect(overlay.computedStyle?.transitionDurations).toEqual(listOf(CssLength.ms(0f)))
        expect(overlay.computedStyle?.resolveEffectiveTransitions().orEmpty().isEmpty()).toBe(true)

        overlay.autoHideController.showOverlay(scheduleHide = false)
        val fadeInSpecs = overlay.computedStyle?.resolveEffectiveTransitions().orEmpty()
        expect(fadeInSpecs.any { it.matches("opacity") && it.durationMs >= 150f }).toBe(true)

        host.dispose()

    }
}

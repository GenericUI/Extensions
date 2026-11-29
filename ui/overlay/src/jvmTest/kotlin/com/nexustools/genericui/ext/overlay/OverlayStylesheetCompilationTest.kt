package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.ext.overlay.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.sass.SassCompiler
import java.io.File
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val overlayStylesheetCompilationSuite: JestSuiteNode = jestSuite("OverlayStylesheetCompilationTest") {

    it("testOverlayStyleScssAndRawThemeScssCompileCleanlyAndIsolateThemeTokens") {

        // 1. Generic style.scss compiles cleanly with zero $theme variables and exposes @keyframes
        val defaultSheet = OverlayExtension.defaultStyleSheet()
        expect(defaultSheet.rules.isNotEmpty()).toBe(true)
        expect(defaultSheet.keyframes.containsKey("overlayFadeIn")).toBe(true)
        expect(defaultSheet.keyframes.containsKey("overlayFadeOut")).toBe(true)

        val styleScss = Resources.getRawText(R.style.style)
        expect(styleScss).toBeNotNull(); if (styleScss == null) throw AssertionError("Expected styleScss to be non-null")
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


    it("testAtomicHiddenFadeBetweenEmbeddedTitleBarControlsAndPersistentRoot") {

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


    it("testOverlayHostPropagatesAndRestoresCursorHiddenClasses") {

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

        // Detaching or entering PiP clears cursor-hidden classes.
        val hideCursorOverlay = YoutubePlayerOverlay()
        host.attachOverlay(hideCursorOverlay)
        hideCursorOverlay.autoHideController.hideOverlay(instant = true)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(true)
        host.setPictureInPictureMode(true)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(swappedTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(false)

        host.setPictureInPictureMode(false)
        hideCursorOverlay.autoHideController.hideOverlay(instant = true)
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(true)
        host.detachOverlay()
        expect(host.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(host.overlayRoot.hasClass("gui-overlay-cursor-hidden")).toBe(false)
        expect(swappedTarget.hasClass("gui-overlay-host-target-cursor-hidden")).toBe(false)

        host.dispose()

    }
}

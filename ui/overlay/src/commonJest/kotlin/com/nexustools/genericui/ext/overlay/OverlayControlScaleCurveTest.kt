package com.nexustools.genericui.ext.overlay

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val overlayControlScaleCurveSuite: JestSuiteNode = jestSuite("OverlayControlScaleCurveTest") {
    it("scales monotonically with concave saturation from phone to tablet while capping at asymptotic max", timeoutMs = 10_000L) {
        val phonePortrait = OverlayControlScaleCurve.compute(411, 231, isTouchPrimary = true)
        val phoneLandscape = OverlayControlScaleCurve.compute(891, 411, isTouchPrimary = true)
        val tabletSplit = OverlayControlScaleCurve.compute(680, 382, isTouchPrimary = true)
        val tabletFull = OverlayControlScaleCurve.compute(1280, 800, isTouchPrimary = true)
        val largeDisplay = OverlayControlScaleCurve.compute(3840, 2160, isTouchPrimary = true)

        expect(phonePortrait.circleButtonDp >= 42).toBe(true)
        expect(phonePortrait.pillHeightDp >= 40).toBe(true)
        expect(phonePortrait.pillInnerButtonDp >= 34).toBe(true)

        expect(tabletSplit.circleButtonDp > phonePortrait.circleButtonDp).toBe(true)
        expect(tabletFull.circleButtonDp >= tabletSplit.circleButtonDp).toBe(true)
        expect(tabletFull.primaryButtonDp > phonePortrait.primaryButtonDp).toBe(true)
        expect(tabletFull.captionFontSizePx > phonePortrait.captionFontSizePx).toBe(true)

        // Concave gain diminishes and enforces strict maximums on huge displays
        val firstJump = tabletFull.circleButtonDp - phonePortrait.circleButtonDp
        val hugeJump = largeDisplay.circleButtonDp - tabletFull.circleButtonDp
        expect(hugeJump <= firstJump).toBe(true)

        expect(largeDisplay.circleButtonDp <= 56).toBe(true)
        expect(largeDisplay.pillHeightDp <= 54).toBe(true)
        expect(largeDisplay.pillInnerButtonDp <= 46).toBe(true)
        expect(largeDisplay.secondaryButtonDp <= 72).toBe(true)
        expect(largeDisplay.primaryButtonDp <= 88).toBe(true)
        expect(phoneLandscape.circleButtonDp in 46..56).toBe(true)
    }

    it("applies compact safety floor for sub-180dp mini/PiP containers", timeoutMs = 10_000L) {
        val phone = OverlayControlScaleCurve.compute(411, 231, isTouchPrimary = true)
        val mini = OverlayControlScaleCurve.compute(200, 112, isTouchPrimary = true)

        expect(mini.circleButtonDp < phone.circleButtonDp).toBe(true)
        expect(mini.primaryButtonDp < phone.primaryButtonDp).toBe(true)
        expect(mini.circleButtonDp >= 24).toBe(true)
    }

    it("parameterizes referenceHeightDp via optional referenceAspectRatio", timeoutMs = 10_000L) {
        val squareAspect = OverlayControlScaleCurve.compute(
            containerWidthDp = 640,
            containerHeightDp = 640,
            isTouchPrimary = false,
            referenceAspectRatio = 1.0f
        )
        val ultraWideAspect = OverlayControlScaleCurve.compute(
            containerWidthDp = 640,
            containerHeightDp = 640,
            isTouchPrimary = false,
            referenceAspectRatio = 21f / 9f
        )

        expect(squareAspect.referenceHeightDp > ultraWideAspect.referenceHeightDp).toBe(true)
        expect(squareAspect.primaryButtonDp >= ultraWideAspect.primaryButtonDp).toBe(true)
        expect(squareAspect.secondaryButtonDp >= ultraWideAspect.secondaryButtonDp).toBe(true)
    }
}

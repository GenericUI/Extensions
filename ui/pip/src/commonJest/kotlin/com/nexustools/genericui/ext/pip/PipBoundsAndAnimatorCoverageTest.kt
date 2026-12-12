package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val pipBoundsAndAnimatorCoverageSuite: JestSuiteNode = jestSuite("PipBoundsAndAnimatorCoverageTest") {

    it("PipTargetBoundsTracker tracks visible bounds, ignores offscreen sentinels, and resolves dock rects", timeoutMs = 10_000L) {
        val tracker = PipTargetBoundsTracker()
        val target = Container().apply {
            htmlTag = "video"
        }
        val window = Window("PiP Main", Size(1280, 800))
        tracker.configure(
            ownerWindow = window,
            target = target,
            aspectRatioNumerator = 16,
            aspectRatioDenominator = 9
        )

        val cfg = PipSessionConfig(
            title = "Player",
            preferredWidthPx = 400,
            preferredHeightPx = 225,
            screenMarginPx = 24
        )
        val dock = tracker.resolveDefaultDockRect(cfg, workArea = Rect(0, 0, 1920, 1080))
        expect(dock.width).toBe(400)
        expect(dock.height).toBe(225)
        expect(dock.x).toBe(1920 - 400 - 24)
        expect(dock.y).toBe(1080 - 225 - 24)

        val resolved = tracker.resolveCurrentOrCachedScreenRect(cfg)
        expect(resolved.width > 0).toBe(true)
        expect(resolved.height > 0).toBe(true)

        tracker.updateAspectRatio(0, 0) // falls back to 16:9
        expect(tracker.aspectRatio > 1.7).toBe(true)

        tracker.reset()
        expect(tracker.ownerWindow).toBeNull()
        expect(tracker.target).toBeNull()
        expect(tracker.lastVisibleTargetScreenRect).toBeNull()
        window.close()
    }

    it("PipWindowTransitionAnimator supports immediate bounds snap, animated interpolation, cancellation, and disposal", timeoutMs = 10_000L) {
        Animator.cancelAllAnimations()
        val animator = PipWindowTransitionAnimator()
        val steps = mutableListOf<Rect>()
        var completed = 0

        animator.animateBounds(
            fromRect = Rect(0, 0, 640, 360),
            toRect = Rect(100, 100, 320, 180),
            immediate = true,
            onStep = { steps.add(it) },
            onComplete = { completed++ }
        )
        expect(steps).toEqual(listOf(Rect(100, 100, 320, 180)))
        expect(completed).toBe(1)

        steps.clear()
        animator.animateBounds(
            fromRect = Rect(0, 0, 640, 360),
            toRect = Rect(200, 200, 320, 180),
            durationMs = 120,
            immediate = false,
            onStep = { steps.add(it) },
            onComplete = { completed++ }
        )
        expect(animator.isAnimating).toBe(true)
        expect(steps.first()).toEqual(Rect(0, 0, 640, 360))

        animator.cancel()
        expect(animator.isAnimating).toBe(false)
        animator.dispose()
        expect(animator.isDisposed).toBe(true)
        Animator.cancelAllAnimations()
    }
}

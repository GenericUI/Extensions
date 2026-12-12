package com.nexustools.genericui.ext.engine.animation

import com.nexustools.genericui.core.FramePresentTarget
import kotlin.math.abs
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class FakeFramePresentTarget : FramePresentTarget {
    override var presentedFrameCount: Long = 0L
    private val listeners = mutableListOf<(Long, Double) -> Unit>()

    override fun addBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        listeners.add(listener)
    }

    override fun removeBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        listeners.remove(listener)
    }

    fun fireVBlank(frameIndex: Long, timestampMs: Double) {
        presentedFrameCount = frameIndex
        for (listener in listeners.toList()) {
            listener(frameIndex, timestampMs)
        }
    }
}

@JestSuite
val vBlankAnimationAndCurvesSuite: JestSuiteNode = jestSuite("VBlankAnimationAndCurvesTest") {

    it("all31EasingFunctionsMatchExactEndpointsAndFiniteMidpoints") {

        expect(EasingFunction.entries.size).toEqual(31)
        for (easing in EasingFunction.entries) {
            expect(kotlin.math.abs((easing.sample(0f)) - (0f)) <= (1e-5f)).toBe(true)
            expect(kotlin.math.abs((easing.sample(1f)) - (1f)) <= (1e-5f)).toBe(true)
            val mid = easing.sample(0.5f)
            expect(mid.isFinite()).toBe(true)
            expect(mid in -0.5f..1.5f).toBe(true)
        }

    }


    it("cubicBezierSpringWaveAndHermiteCurvesEvaluateAccurately") {

        val bezier = CubicBezierCurve(0.42f, 0f, 0.58f, 1f)
        expect(kotlin.math.abs((bezier.sample(0f)) - (0f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((bezier.sample(0.5f)) - (0.5f)) <= (1e-2f)).toBe(true)
        expect(kotlin.math.abs((bezier.sample(1f)) - (1f)) <= (1e-4f)).toBe(true)

        val spring = SpringDamperCurve(stiffness = 220f, dampingRatio = 0.65f, settlingDurationSeconds = 1.0f)
        expect(kotlin.math.abs((spring.sample(0f)) - (0f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((spring.sample(1f)) - (1f)) <= (1e-4f)).toBe(true)
        // Underdamped spring overshoots > 1.0 before settling
        val peak = (1..20).maxOf { spring.sample(it / 20f) }
        expect(peak > 1.0f).toBe(true)

        val wave = WaveMathCurve(frequencyHz = 1f, amplitude = 2f, shape = WaveShape.SINE)
        expect(kotlin.math.abs((wave.sample(0f)) - (0f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((wave.sample(0.25f)) - (2f)) <= (1e-3f)).toBe(true)
        expect(kotlin.math.abs((wave.sample(0.75f)) - (-2f)) <= (1e-3f)).toBe(true)

        val spline = HermiteSplineCurve(
            listOf(
                HermiteKeyframe(0f, 10f, outTangent = 0f),
                HermiteKeyframe(0.5f, 50f, inTangent = 0f, outTangent = 0f),
                HermiteKeyframe(1f, 20f, inTangent = 0f)
            )
        )
        expect(kotlin.math.abs((spline.sample(0f)) - (10f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((spline.sample(0.5f)) - (50f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((spline.sample(1f)) - (20f)) <= (1e-4f)).toBe(true)

    }


    it("vblankDriverAndLambdaClipDeliverZeroDriftMonotonicProgressOnFramePresentTarget") {

        val target = FakeFramePresentTarget()
        val scheduler = AnimationScheduler()
        val driver = VBlankAnimationDriver(scheduler)
        driver.bindToFramePresentTarget(target)

        val recorded = mutableListOf<Float>()
        var completed = false
        scheduler.playLambda(
            durationSeconds = 1.0f,
            curve = EasingFunction.LINEAR,
            wrapMode = AnimationWrapMode.ONCE,
            onComplete = { completed = true }
        ) { progress ->
            recorded.add(progress)
        }

        expect(scheduler.activeClipCount).toEqual(1)

        target.fireVBlank(1L, 1000.0)
        target.fireVBlank(2L, 1250.0)
        target.fireVBlank(3L, 1500.0)
        target.fireVBlank(4L, 1750.0)
        target.fireVBlank(5L, 2000.0)

        expect(recorded.size).toEqual(5)
        expect(kotlin.math.abs((recorded[0]) - (0.0f)) <= (1e-5f)).toBe(true)
        expect(kotlin.math.abs((recorded[1]) - (0.25f)) <= (1e-5f)).toBe(true)
        expect(kotlin.math.abs((recorded[2]) - (0.50f)) <= (1e-5f)).toBe(true)
        expect(kotlin.math.abs((recorded[3]) - (0.75f)) <= (1e-5f)).toBe(true)
        expect(kotlin.math.abs((recorded[4]) - (1.0f)) <= (1e-5f)).toBe(true)
        expect(completed).toBe(true)
        expect(scheduler.activeClipCount).toEqual(0)

        for (i in 1 until recorded.size) {
            expect(recorded[i] > recorded[i - 1]).toBe(true)
        }
        driver.unbind()

    }


    it("wrapModesPingPongLoopAndSequentialTimelineWorkCorrectly") {

        val scheduler = AnimationScheduler()
        val pingPongValues = mutableListOf<Float>()
        val clip = scheduler.playLambda(
            durationSeconds = 1.0f,
            curve = EasingFunction.LINEAR,
            wrapMode = AnimationWrapMode.PING_PONG
        ) { p ->
            pingPongValues.add(p)
        }

        scheduler.evaluateAtVBlank(1L, 0.0)
        scheduler.evaluateAtVBlank(2L, 500.0)
        scheduler.evaluateAtVBlank(3L, 1500.0)
        scheduler.evaluateAtVBlank(4L, 2000.0)
        expect(kotlin.math.abs((pingPongValues[0]) - (0f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((pingPongValues[1]) - (0.5f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((pingPongValues[2]) - (0.5f)) <= (1e-4f)).toBe(true)
        expect(abs(pingPongValues[3] - 0f) < 1e-4f).toBe(true)

        scheduler.stop(clip)

        var firstVal = 0f
        var secondVal = 0f
        val group = AnimationTimelineGroup(
            mode = TimelinePlaybackMode.SEQUENTIAL,
            children = listOf(
                LambdaAnimationClip(0.5f) { firstVal = it },
                LambdaAnimationClip(0.5f) { secondVal = it }
            )
        )
        scheduler.play(group)
        scheduler.evaluateAtVBlank(5L, 0.0)
        scheduler.evaluateAtVBlank(6L, 250.0)
        expect(kotlin.math.abs((firstVal) - (0.5f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((secondVal) - (0f)) <= (1e-4f)).toBe(true)

        scheduler.evaluateAtVBlank(7L, 750.0)
        expect(kotlin.math.abs((firstVal) - (1f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((secondVal) - (0.5f)) <= (1e-4f)).toBe(true)

    }
}

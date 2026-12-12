package com.nexustools.genericui.ext.engine.animation

import com.nexustools.genericui.ext.engine.math.Vec2f
import com.nexustools.genericui.ext.engine.math.Vec3f
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val propertyTweenAndTimelineSuite: JestSuiteNode = jestSuite("PropertyTweenAndTimelineTest") {

    it("propertyTweenAnimationsSupportFloatVec2fVec3fRgbaLoopYoyoClampAndPauseResume") {
        val scheduler = AnimationScheduler()

        var fVal = 0f
        var v2Val = Vec2f.ZERO
        var v3Val = Vec3f.ZERO
        var colorVal = RgbaColor(0, 0, 0, 255)
        var completed = false

        val fTween = PropertyTweenAnimation.ofFloat(
            durationSeconds = 1f,
            start = 10f,
            end = 110f,
            curve = EasingFunction.QUAD_IN_OUT,
            wrapMode = AnimationWrapMode.ONCE,
            onComplete = { completed = true }
        ) { fVal = it }

        val v2Tween = PropertyTweenAnimation.ofVec2f(
            durationSeconds = 1f,
            start = Vec2f(0f, 0f),
            end = Vec2f(100f, 200f),
            wrapMode = AnimationWrapMode.LOOP
        ) { v2Val = it }

        val v3Tween = PropertyTweenAnimation.ofVec3f(
            durationSeconds = 1f,
            start = Vec3f(0f, 0f, 0f),
            end = Vec3f(10f, 20f, 30f),
            wrapMode = AnimationWrapMode.PING_PONG
        ) { v3Val = it }

        val colorTween = PropertyTweenAnimation.ofRgbaColor(
            durationSeconds = 1f,
            start = RgbaColor(0, 100, 200, 0),
            end = RgbaColor(200, 200, 100, 255),
            wrapMode = AnimationWrapMode.CLAMP_FOREVER
        ) { colorVal = it }

        scheduler.play(fTween)
        scheduler.play(v2Tween)
        scheduler.play(v3Tween)
        scheduler.play(colorTween)
        expect(scheduler.activeClipCount).toEqual(4)

        // Start at t=0
        scheduler.evaluateAtVBlank(1L, 0.0)
        expect(fVal).toBeCloseTo(10f, 3)

        // Pause fTween at t=500ms, advance to 1000ms, then resume
        scheduler.evaluateAtVBlank(2L, 500.0)
        expect(fVal).toBeCloseTo(60f, 2)
        expect(v2Val.x).toBeCloseTo(50f, 2)
        expect(v3Val.z).toBeCloseTo(15f, 2)
        expect(colorVal.r).toEqual(100)

        scheduler.pause(fTween)
        expect(fTween.isPaused).toBe(true)
        scheduler.evaluateAtVBlank(3L, 1000.0)
        // fTween stayed paused at 60 while others advanced
        expect(fVal).toBeCloseTo(60f, 2)
        // v2Tween looped back near 0 at 1000ms
        expect(v2Val.x).toBeCloseTo(0f, 2)
        // colorTween clamped at end
        expect(colorVal.r).toEqual(200)
        expect(colorVal.a).toEqual(255)

        // Resume at 1000ms: totalPausedMs = 500ms, so 1500ms reaches t=1.0 for fTween
        scheduler.resume(fTween)
        expect(fTween.isPaused).toBe(false)
        scheduler.evaluateAtVBlank(4L, 1500.0)
        expect(fVal).toBeCloseTo(110f, 2)
        expect(completed).toBe(true)
        // PING_PONG at 1500ms (1.5 cycles) returns halfway back
        expect(v3Val.z).toBeCloseTo(15f, 2)

        // ONCE clip pruned automatically
        expect(scheduler.activeClipCount).toEqual(3)
        scheduler.stopAll()
        expect(scheduler.activeClipCount).toEqual(0)
    }

    it("parallelTimelineGroupEmptyGroupAndAllWaveShapesEvaluateCorrectly") {
        var a = 0f
        var b = 0f
        val group = AnimationTimelineGroup(
            mode = TimelinePlaybackMode.PARALLEL,
            children = listOf(
                LambdaAnimationClip(0.5f) { a = it },
                LambdaAnimationClip(1.0f) { b = it }
            )
        )
        expect(group.durationSeconds).toBeCloseTo(1.0f, 4)

        val scheduler = AnimationScheduler()
        scheduler.play(group)
        scheduler.evaluateAtVBlank(1L, 0.0)
        scheduler.evaluateAtVBlank(2L, 500.0)
        expect(a).toBeCloseTo(1f, 3)
        expect(b).toBeCloseTo(0.5f, 3)

        // Empty timeline group handles evaluation without error
        val emptyGroup = AnimationTimelineGroup(TimelinePlaybackMode.SEQUENTIAL, emptyList())
        emptyGroup.evaluateAtVBlank(0.0)
        emptyGroup.evaluateAtVBlank(10.0)
        expect(emptyGroup.isFinished).toBe(true)

        for (shape in WaveShape.entries) {
            val wave = WaveMathCurve(frequencyHz = 2f, amplitude = 1.5f, decay = 0.5f, shape = shape)
            val s0 = wave.sample(0f)
            val sMid = wave.sample(0.37f)
            expect(s0.isFinite()).toBe(true)
            expect(sMid.isFinite()).toBe(true)
        }
    }
}

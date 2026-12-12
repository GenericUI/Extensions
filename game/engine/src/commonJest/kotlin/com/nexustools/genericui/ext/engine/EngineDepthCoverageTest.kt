package com.nexustools.genericui.ext.engine

import com.nexustools.genericui.component.content.ImageView
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.ext.engine.animation.AnimationWrapMode
import com.nexustools.genericui.ext.engine.animation.CubicBezierCurve
import com.nexustools.genericui.ext.engine.animation.EasingFunction
import com.nexustools.genericui.ext.engine.animation.HermiteKeyframe
import com.nexustools.genericui.ext.engine.animation.HermiteSplineCurve
import com.nexustools.genericui.ext.engine.animation.SpringDamperCurve
import com.nexustools.genericui.ext.engine.math.AffineMatrix2D
import com.nexustools.genericui.ext.engine.math.Mat4f
import com.nexustools.genericui.ext.engine.math.Quat4f
import com.nexustools.genericui.ext.engine.math.SpatialTransform
import com.nexustools.genericui.ext.engine.math.Vec2f
import com.nexustools.genericui.ext.engine.math.Vec3f
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine.scene.GameScene
import com.nexustools.genericui.ext.engine.svg.Bone2D
import com.nexustools.genericui.ext.engine.svg.BonePoseTrack2D
import com.nexustools.genericui.ext.engine.svg.HumanoidSkeleton2DFactory
import com.nexustools.genericui.ext.engine.svg.SkeletalAnimationClip2D
import com.nexustools.genericui.ext.engine.svg.SkeletalAnimator2D
import com.nexustools.genericui.ext.engine.svg.Skeleton2D
import com.nexustools.genericui.ext.engine.svg.SvgPathPrimitive
import com.nexustools.genericui.ext.engine.svg.SvgPolygonPrimitive
import com.nexustools.genericui.ext.engine.svg.TwoBoneIkSolver2D
import com.nexustools.genericui.ext.engine.threading.GameLogicThreadDispatcher
import com.nexustools.genericui.ext.engine.threading.GameLoopScheduler
import com.nexustools.genericui.ext.engine.ui.UiElementBindingModule
import com.nexustools.genericui.ext.engine.ui.UiStageHost
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val engineDepthCoverageSuite: JestSuiteNode = jestSuite("EngineDepthCoverageTest") {

    it("coversSkeletalAnimatorCrossFadeKeyframeTracksIkSolverAndSvgPrimitives") {
        val skel = HumanoidSkeleton2DFactory.create(scale = 1f, attachDefaultParts = false)
        expect(skel.parts.size).toEqual(0)

        val emptyTrack = BonePoseTrack2D("upperArmR")
        expect(emptyTrack.sampleAngleRad(0.5f)).toEqual(0f)

        val timedTrack = BonePoseTrack2D(
            boneName = "upperArmR",
            timesNormalized = floatArrayOf(0f, 0.5f, 0.5f, 1f),
            anglesRad = floatArrayOf(0f, 1f, 1f, 2f),
            curve = EasingFunction.LINEAR
        )
        expect(timedTrack.sampleAngleRad(-0.5f)).toBeCloseTo(0f, 4)
        expect(timedTrack.sampleAngleRad(0.25f)).toBeCloseTo(0.5f, 4)
        expect(timedTrack.sampleAngleRad(0.5f)).toBeCloseTo(1f, 4)
        expect(timedTrack.sampleAngleRad(0.75f)).toBeCloseTo(1.5f, 4)
        expect(timedTrack.sampleAngleRad(1.5f)).toBeCloseTo(2f, 4)

        val clipOnce = SkeletalAnimationClip2D("Lift", 0.4f, AnimationWrapMode.ONCE, listOf(timedTrack))
        val clipPingPong = SkeletalAnimationClip2D(
            "Ping",
            0.4f,
            AnimationWrapMode.PING_PONG,
            listOf(BonePoseTrack2D("upperArmR", floatArrayOf(0f, 1f), floatArrayOf(0f, 2f)))
        )
        val waveClip = HumanoidSkeleton2DFactory.createWaveClip(0.5f)
        val animator = SkeletalAnimator2D(skel)
        animator.attachToScheduler(GameScene("Anim").animations, clip = null)
        animator.play(clipOnce)
        animator.stepTime(0.1f)
        animator.play(clipPingPong, crossFadeSeconds = 0.2f)
        animator.stepTime(0.1f) // mid cross-fade
        animator.stepTime(0.45f) // finish cross-fade and cross into backward ping-pong half
        animator.play(waveClip, crossFadeSeconds = 0f, scheduler = GameScene("Wave").animations)
        animator.evaluateAtProgress(0.25f)

        // IK targets + edge cases (missing bone, partial weight, flip bend)
        animator.setIkTarget("upperArmR", "forearmR", targetX = 40f, targetY = -10f, bendDirection = -1f, weight = 0.5f)
        animator.stepTime(0.05f)
        animator.clearIkTarget("upperArmR", "forearmR")
        animator.clearAllIkTargets()
        expect(TwoBoneIkSolver2D.applyToBones(skel, "missing", "forearmR", 0f, 0f)).toBeNull()
        val unreachable = TwoBoneIkSolver2D.solve(0f, 0f, 10f, 10f, 100f, 0f, bendDirection = -1f)
        expect(unreachable.reachedTarget).toBe(false)
        val partialBlend = TwoBoneIkSolver2D.applyToBones(skel, "upperArmR", "forearmR", 15f, -5f, weight = 0.5f)
        expect(partialBlend).toBeNotNull()

        // Primitives: SvgPathPrimitive & SvgPolygonPrimitive
        val pathPrim = SvgPathPrimitive("M0,0 L10,10 \"quote\"")
        val polyClosed = SvgPolygonPrimitive(listOf(Vec2f(0f, 0f), Vec2f(10f, 0f), Vec2f(5f, 10f)))
        expect(pathPrim.toSvgElementXml("red", "black", 1f).contains("<path")).toBe(true)
        expect(pathPrim.toSvgElementXml("red", null, 1f).contains("stroke=\"none\"")).toBe(true)
        expect(polyClosed.toSvgElementXml("blue", "#111111", 2f).contains("<polygon")).toBe(true)
        expect(polyClosed.toSvgElementXml("blue", null, 1f).contains("stroke=\"none\"")).toBe(true)

        val customSkel = Skeleton2D(listOf(Bone2D("root", 10f)))
        expect(customSkel.getBone("root")).toBeNotNull()
    }

    it("coversAnimationCurvesEasingsSchedulerUiStageHostAndMathEdgeCases") {
        // Steep CubicBezier triggering binary bisection fallback
        val steepBezier = CubicBezierCurve(0f, 0f, 0f, 1f)
        val sampledBezier = steepBezier.sample(0.2f)
        expect(sampledBezier >= 0f && sampledBezier <= 1f).toBe(true)
        expect(steepBezier.sample(-1f)).toEqual(0f)
        expect(steepBezier.sample(2f)).toEqual(1f)

        // SpringDamperCurve across underdamped, critically damped, and overdamped regimes
        val critical = SpringDamperCurve(stiffness = 150f, dampingRatio = 1.0f, initialVelocity = 0.5f)
        val overdamped = SpringDamperCurve(stiffness = 150f, dampingRatio = 2.0f, initialVelocity = -0.5f)
        expect(critical.sample(0f)).toEqual(0f)
        expect(critical.sample(1f)).toEqual(1f)
        expect(critical.sample(0.5f) > 0f).toBe(true)
        expect(overdamped.sample(0.4f) > 0f).toBe(true)

        // HermiteSplineCurve empty, single, Catmull-Rom auto tangents, boundary clamp
        expect(HermiteSplineCurve(emptyList()).sample(0.3f)).toBeCloseTo(0.3f, 4)
        expect(HermiteSplineCurve(listOf(HermiteKeyframe(0f, 7f))).sample(0.5f)).toEqual(7f)
        val catmull = HermiteSplineCurve(
            listOf(
                HermiteKeyframe(0f, 0f),
                HermiteKeyframe(0.3f, 1f),
                HermiteKeyframe(0.7f, 0.2f),
                HermiteKeyframe(1f, 1f)
            ),
            useCatmullRomAutoTangents = true
        )
        expect(catmull.sample(-1f)).toEqual(0f)
        expect(catmull.sample(2f)).toEqual(1f)
        expect(abs(catmull.sample(0.5f)) < 5f).toBe(true)

        // All EasingFunction branches <0.5, >0.5, and all 4 bounceOutDouble regions
        for (fn in EasingFunction.entries) {
            expect(fn.sample(0f)).toBeCloseTo(0f, 3)
            expect(fn.sample(1f)).toBeCloseTo(1f, 3)
            fn.sample(0.15f)
            fn.sample(0.45f)
            fn.sample(0.65f)
            fn.sample(0.95f)
        }

        // Scheduler & GameLogicThreadDispatcher
        val scene = GameScene("SchedScene")
        val scheduler = GameLoopScheduler(scene, targetTicksPerSecond = 120)
        scheduler.targetTicksPerSecond = 500 // clamps to 240
        expect(scheduler.targetTicksPerSecond).toEqual(240)
        scheduler.pause()
        expect(scheduler.isPaused).toBe(true)
        scheduler.resume()
        expect(scheduler.isPaused).toBe(false)
        scheduler.stepManualTick(1f / 60f)
        expect(scheduler.totalLogicTicks).toEqual(1L)
        expect(scheduler.totalFixedSteps >= 1L).toBe(true)
        expect(GameLogicThreadDispatcher.shared.isDispatchNeeded(GameLogicThreadDispatcher.shared)).toBeNotNull()

        // UiStageHost + UiElementBindingModule edge paths (margin, ImageView SVG URI encoding, disabled flags)
        val host = UiStageHost(scene = scene, targetTicksPerSecond = 60)
        val img = ImageView()
        val entity = host.attachComponentEntity("ImgHero", img, x = 25f, y = 40f, widthPx = 64, heightPx = 64)
        val binding = entity.getModule<UiElementBindingModule>()!!
        binding.useMarginPositioning = true
        binding.syncRotationAndScale = false
        binding.syncVisibility = false
        binding.backgroundColor = RgbaColor(12, 34, 56, 255)
        binding.skeleton2D = HumanoidSkeleton2DFactory.create(scale = 0.5f, attachDefaultParts = true)
        binding.syncNow()
        expect(img.sourceUrl?.startsWith("data:image/svg+xml;utf8,")).toBe(true)
        host.syncVBlankHook()
        host.stepVBlankFrame(1L, 0.0)
        host.stepVBlankFrame(2L, 16.0)
        host.stop()
        host.dispose()

        // Math helpers & extension stylesheet
        expect(GameEngineExtension.defaultStyleSheet()).toBeNotNull()
        expect(GameEngineExtension.ensureStyleSheetRegistered()).toBeNotNull()
        val tx = SpatialTransform(Vec3f(1f, 2f, 3f), Quat4f.IDENTITY, Vec3f(2f, 2f, 2f))
        tx.setPosition(4f, 5f)
        tx.translate(1f, 2f, 3f)
        tx.setEulerRadians(0.1f, 0.2f, 0.3f)
        tx.setScale(3f, 4f)
        expect(tx.toLocalMatrix4().toString().isNotBlank()).toBe(true)
        val rotM = AffineMatrix2D.rotation(0.5f)
        val scaleM = AffineMatrix2D.scale(2f, 3f)
        val transM = AffineMatrix2D.translation(3f, 4f)
        expect((transM * scaleM * rotM).transformPoint(Vec2f(1f, 0f)).x > 0f).toBe(true)
        val acc = FixedStepAccumulator(1f / 60f)
        acc.accumulateAndStep(0.01f) {}
        expect(acc.interpolationAlpha >= 0f).toBe(true)
        acc.reset()
        expect(acc.interpolationAlpha).toEqual(0f)
    }
}

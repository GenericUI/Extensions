package com.nexustools.genericui.ext.engine

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.engine.animation.AnimationScheduler
import com.nexustools.genericui.ext.engine.animation.AnimationTimelineGroup
import com.nexustools.genericui.ext.engine.animation.AnimationWrapMode
import com.nexustools.genericui.ext.engine.animation.CubicBezierCurve
import com.nexustools.genericui.ext.engine.animation.EasingFunction
import com.nexustools.genericui.ext.engine.animation.HermiteKeyframe
import com.nexustools.genericui.ext.engine.animation.HermiteSplineCurve
import com.nexustools.genericui.ext.engine.animation.PropertyTweenAnimation
import com.nexustools.genericui.ext.engine.animation.SpringDamperCurve
import com.nexustools.genericui.ext.engine.animation.TimelinePlaybackMode
import com.nexustools.genericui.ext.engine.animation.VBlankAnimationDriver
import com.nexustools.genericui.ext.engine.animation.WaveMathCurve
import com.nexustools.genericui.ext.engine.animation.WaveShape
import com.nexustools.genericui.ext.engine.math.AffineMatrix2D
import com.nexustools.genericui.ext.engine.math.Mat4f
import com.nexustools.genericui.ext.engine.math.Quat4f
import com.nexustools.genericui.ext.engine.math.SpatialTransform
import com.nexustools.genericui.ext.engine.math.Vec2f
import com.nexustools.genericui.ext.engine.math.Vec3f
import com.nexustools.genericui.ext.engine.scene.EntityModule
import com.nexustools.genericui.ext.engine.scene.EntityTemplate
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine.scene.GameInputState
import com.nexustools.genericui.ext.engine.scene.GameScene
import com.nexustools.genericui.ext.engine.scene.InputActionMap
import com.nexustools.genericui.ext.engine.scene.SceneEntity
import com.nexustools.genericui.ext.engine.scene.StageClock
import com.nexustools.genericui.ext.engine.scene.TagAndLayerMask
import com.nexustools.genericui.ext.engine.scene.WorldSubsystem
import com.nexustools.genericui.ext.engine.svg.Bone2D
import com.nexustools.genericui.ext.engine.svg.BonePoseTrack2D
import com.nexustools.genericui.ext.engine.svg.HumanoidSkeleton2DFactory
import com.nexustools.genericui.ext.engine.svg.IkTarget2D
import com.nexustools.genericui.ext.engine.svg.SkeletalAnimationClip2D
import com.nexustools.genericui.ext.engine.svg.SkeletalAnimator2D
import com.nexustools.genericui.ext.engine.svg.Skeleton2D
import com.nexustools.genericui.ext.engine.svg.SvgBonePart
import com.nexustools.genericui.ext.engine.svg.SvgCirclePrimitive
import com.nexustools.genericui.ext.engine.svg.SvgPathPrimitive
import com.nexustools.genericui.ext.engine.svg.SvgPolygonPrimitive
import com.nexustools.genericui.ext.engine.svg.SvgRectPrimitive
import com.nexustools.genericui.ext.engine.svg.TwoBoneIkSolver2D
import com.nexustools.genericui.ext.engine.threading.GameLogicThreadDispatcher
import com.nexustools.genericui.ext.engine.threading.GameLoopScheduler
import com.nexustools.genericui.ext.engine.threading.PlatformGameLogicThread
import com.nexustools.genericui.ext.engine.ui.UiCollision2DHelper
import com.nexustools.genericui.ext.engine.ui.UiElementBindingModule
import com.nexustools.genericui.ext.engine.ui.UiStageHost
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.gamepad.ControllerHardwareProfile
import com.nexustools.knode.gamepad.GamepadAxis
import com.nexustools.knode.gamepad.GamepadAxis2D
import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.knode.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.gamepad.GamepadManager
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Runnable
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.PI

private class W14EngineModule : EntityModule()
private class W14AltEngineModule : EntityModule()
private class W14NoOpSubsystem : WorldSubsystem
private class W14MissingSubsystem : WorldSubsystem

private class W14FakeFrameTarget : FramePresentTarget {
    override var presentedFrameCount: Long = 0L
    private val listeners = mutableListOf<(Long, Double) -> Unit>()
    override fun addBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        listeners.add(listener)
    }
    override fun removeBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        listeners.remove(listener)
    }
}

@JestSuite
val wave14GameEngineCoverageSuite: JestSuiteNode = jestSuite("Wave14GameEngineCoverageTest") {

    it("covers SceneEntity, GameScene, EntityTemplate, TagAndLayerMask, GameInputState, InputActionMap, and threading helpers", timeoutMs = 15_000L) {
        val scene = GameScene("W14Scene")
        try {
            val acc = FixedStepAccumulator()
            expect(acc.maxFixedStepsPerTick >= 1).toBe(true)
            val clock = StageClock()
            expect(clock.fixedStepSeconds > 0f).toBe(true)

            val sub = W14NoOpSubsystem()
            scene.registerSubsystem(sub)
            expect(scene.getSubsystem<W14MissingSubsystem>()).toBeNull()
            scene.stepLogicTick(1f / 60f, acc)
            scene.renderAtVBlank(1L, 1f / 60f, 16.0)
            expect(scene.unregisterSubsystem(W14MissingSubsystem())).toBe(false)

            // SceneEntity reparenting, self-add, removeChild miss, recursive findChildByName, module lookup miss/dup
            val p1 = scene.createEntity("Parent1")
            val p2 = scene.createEntity("Parent2")
            val child = SceneEntity("DeepChild")
            expect(p1.id > 0L).toBe(true)
            expect(p1.addChild(p1)).toBe(p1) // self-child guard
            expect(p1.removeChild(child)).toBe(false) // not yet a child
            p1.addChild(child)
            p2.addChild(child) // reparents from p1
            expect(p1.findChildByName("DeepChild", recursive = true)).toBeNull()
            scene.addEntity(child) // detaches from p2
            expect(child.parent).toBeNull()

            val subHolder = SceneEntity("SubHolder")
            p2.addChild(subHolder)
            val leaf = SceneEntity("TargetLeaf")
            subHolder.addChild(leaf)
            expect(p2.findChildByName("TargetLeaf", recursive = true)).toBe(leaf)

            val mod = W14EngineModule()
            expect(mod.isEnabled).toBe(true)
            expect(mod.entity).toBeNull()
            expect(mod.transform).toBeNull()
            expect(mod.scene).toBeNull()
            p1.addModule(mod)
            expect(p1.addModule(mod)).toBe(mod) // duplicate add early return
            expect(p1.getModule<W14AltEngineModule>()).toBeNull()

            // TagAndLayerMask out-of-range & toggle
            val mask = TagAndLayerMask()
            expect(mask.hasLayer(-1)).toBe(false)
            expect(mask.hasLayer(32)).toBe(false)
            mask.setLayer(-1, true)
            mask.setLayer(32, true)
            mask.setLayer(4, true)
            expect(mask.hasLayer(4)).toBe(true)
            mask.setLayer(4, false)
            expect(mask.hasLayer(4)).toBe(false)

            // EntityTemplate defaults & spawn with customizer + configure
            var customized = false
            var configured = false
            val tpl = EntityTemplate(
                customizer = { customized = true }
            )
            expect(tpl.name).toEqual("Entity")
            val spawned = tpl.spawn(scene = scene, parent = p1) { configured = true }
            expect(customized && configured).toBe(true)
            expect(spawned.parent).toBe(p1)

            // GameInputState empty code fallback & pointer button default helpers + InputActionMap branches
            val gpMgr = GamepadManager()
            gpMgr.setSyntheticController(
                GamepadFrameSnapshot(
                    playerIndex = 0,
                    connected = true,
                    profile = ControllerHardwareProfile.XBOX_ONE_SERIES,
                    pressedButtonsMask = GamepadButton.B.bitMask,
                    justPressedButtonsMask = GamepadButton.B.bitMask,
                    leftStick = GamepadAxis2D.ZERO,
                    rightStick = GamepadAxis2D(0.8f, 0f),
                    rightTrigger = 0.7f
                )
            )
            gpMgr.poll()
            val input = GameInputState(gamepadManager = gpMgr)
            input.notifyKeyDown(KeyEvent(key = "Enter", code = ""))
            expect(input.isKeyDown("Enter")).toBe(true)
            input.notifyKeyUp(KeyEvent(key = "Enter", code = ""))
            expect(input.isKeyDown("Enter")).toBe(false)

            input.notifyPointerDown(PointerEvent(x = 1f, y = 2f, button = 0))
            expect(input.isPointerButtonDown()).toBe(true)
            expect(input.wasPointerButtonJustPressed()).toBe(true)
            input.notifyPointerUp(PointerEvent(x = 1f, y = 2f, button = 0))
            expect(input.wasPointerButtonJustReleased()).toBe(true)

            val map = InputActionMap()
                .bindKey("k", "Space")
                .bindPointerButton("ptr")
                .bindGamepadButton("gpBtn", GamepadButton.B)
                .bindGamepadAxis1D("gpAx", GamepadAxis.RIGHT_TRIGGER)
                .bindGamepadAxis2D("look", useRightStick = true, includeDpad = true)
            expect(map.isActionActive("gpBtn", input)).toBe(true)
            expect(map.isActionActive("gpAx", input)).toBe(true)
            expect(map.isActionActive("look", input)).toBe(true)
            expect(map.wasActionJustPressed("gpBtn", input)).toBe(true)
            expect(map.wasActionJustPressed("missing", input)).toBe(false)
            expect(map.readAxis1D("missing", input)).toEqual(0f)
            expect(map.readAxis1D("k", input)).toEqual(0f)
            expect(map.readAxis1D("ptr", input)).toEqual(0f)
            expect(map.readAxis1D("gpBtn", input)).toEqual(1f)
            expect(map.readAxis1D("gpAx", input) > 0.5f).toBe(true)
            expect(map.readAxis2D("missing", input)).toEqual(Vec2f.ZERO)

            // GameLogicThreadDispatcher & GameLoopScheduler
            val dispatcher = GameLogicThreadDispatcher()
            expect(dispatcher.scope != null).toBe(true)
            expect(dispatcher.isDispatchNeeded(EmptyCoroutineContext)).toBe(true)
            val ranOnDedicated = CompletableDeferred<Boolean>()
            PlatformGameLogicThread.dispatch {
                val neededOnDedicated = dispatcher.isDispatchNeeded(EmptyCoroutineContext)
                var postedDirect = false
                dispatcher.post { postedDirect = true }
                ranOnDedicated.complete(!neededOnDedicated && postedDirect)
            }
            expect(ranOnDedicated.await()).toBe(true)

            val loop = GameLoopScheduler(scene, targetTicksPerSecond = 60)
            expect(loop.scene).toBe(scene)
            expect(loop.fixedAccumulator != null).toBe(true)
            expect(loop.lastTickThreadName).toEqual("")
        } finally {
            scene.dispose()
        }
    }

    it("covers animations, curves, skeleton2D/IK, UI stage/collision/binding, and math edges", timeoutMs = 15_000L) {
        // Animation curves & scheduler & VBlankAnimationDriver
        val scheduler = AnimationScheduler()
        expect(scheduler.lastEvaluatedFrameIndex).toEqual(-1L)
        val tween = PropertyTweenAnimation.ofFloat(1f, 0f, 10f) {}
        expect(tween.startValue).toEqual(0f)
        expect(tween.endValue).toEqual(10f)
        expect(tween.curve).toBe(EasingFunction.LINEAR)
        expect(tween.onComplete).toBeNull()
        scheduler.play(tween, 0.0)
        scheduler.pause(tween)
        scheduler.resume(tween)
        scheduler.evaluateAtVBlank(1L, 100.0)
        scheduler.pause(tween)
        scheduler.resume(tween)

        expect(CubicBezierCurve.EASE.y1).toEqual(0.1f)
        expect(CubicBezierCurve.EASE_IN.x1).toEqual(0.42f)
        expect(CubicBezierCurve.EASE_OUT.x2).toEqual(0.58f)
        expect(CubicBezierCurve.EASE_IN_OUT.y2).toEqual(1f)

        val hermiteZeroDt = HermiteSplineCurve(
            listOf(HermiteKeyframe(0.5f, 1f), HermiteKeyframe(0.5f, 2f)),
            useCatmullRomAutoTangents = true
        )
        expect(hermiteZeroDt.useCatmullRomAutoTangents).toBe(true)
        expect(hermiteZeroDt.sample(0.5f)).toEqual(1f)

        val wave = WaveMathCurve()
        expect(wave.frequencyHz).toEqual(2f)
        expect(wave.amplitude).toEqual(1f)
        expect(wave.phaseOffsetRad).toEqual(0f)
        expect(wave.decay).toEqual(0f)
        expect(wave.shape).toEqual(WaveShape.SINE)

        val critSpring = SpringDamperCurve(stiffness = 180f, dampingRatio = 1.0f, initialVelocity = 0f, settlingDurationSeconds = 1.0f)
        expect(critSpring.stiffness).toEqual(180f)
        expect(critSpring.dampingRatio).toEqual(1.0f)
        expect(critSpring.initialVelocity).toEqual(0f)
        expect(critSpring.settlingDurationSeconds).toEqual(1.0f)
        expect(critSpring.sample(0.5f) > 0f).toBe(true)

        val parallelGroup = AnimationTimelineGroup(
            mode = TimelinePlaybackMode.PARALLEL,
            children = listOf(PropertyTweenAnimation.ofFloat(0.4f, 0f, 1f) {})
        )
        expect(parallelGroup.mode).toEqual(TimelinePlaybackMode.PARALLEL)
        expect(parallelGroup.children.size).toEqual(1)
        expect(parallelGroup.durationSeconds).toEqual(0.4f)

        val fakeTarget = W14FakeFrameTarget()
        val driver = VBlankAnimationDriver(scheduler)
        driver.syncComponentNativeHook() // no bound component
        driver.bindToFramePresentTarget(fakeTarget)
        driver.bindToFramePresentTarget(fakeTarget) // duplicate early return
        driver.unbindComponent()
        driver.unbindFramePresentTarget()

        // Skeleton2D, TwoBoneIkSolver2D, BonePoseTrack2D, SkeletalAnimator2D, primitives
        val emptyTrack = BonePoseTrack2D("missing")
        expect(emptyTrack.timesNormalized.isEmpty()).toBe(true)
        expect(emptyTrack.anglesRad.isEmpty()).toBe(true)
        expect(emptyTrack.curve).toBe(EasingFunction.LINEAR)
        expect(emptyTrack.lambdaAngleEvaluator).toBeNull()
        expect(emptyTrack.sampleAngleRad(0.5f)).toEqual(0f)
        val zeroSpanTrack = BonePoseTrack2D("b", floatArrayOf(0.5f, 0.5f), floatArrayOf(0.1f, 0.2f))
        expect(zeroSpanTrack.sampleAngleRad(0.5f)).toEqual(0.1f)

        val ikRes = TwoBoneIkSolver2D.solve(0f, 0f, 10f, 10f, 0f, 0f, bendDirection = -1f)
        expect(ikRes.endEffectorX.isFinite()).toBe(true)
        expect(ikRes.endEffectorY.isFinite()).toBe(true)

        val walkClip = HumanoidSkeleton2DFactory.createWalkClip()
        val waveClip = HumanoidSkeleton2DFactory.createWaveClip()
        expect(walkClip.tracks.isNotEmpty() && waveClip.tracks.isNotEmpty()).toBe(true)

        val b1 = Bone2D("b1", lengthPx = 10f, parentName = "b2")
        val b2 = Bone2D("b2", lengthPx = 10f, parentName = "b1") // cycle guard
        val cyclicSkel = Skeleton2D(listOf(b1, b2), rootOffsetX = 1f, rootOffsetY = 2f)
        expect(cyclicSkel.rootOffsetX).toEqual(1f)
        expect(cyclicSkel.rootOffsetY).toEqual(2f)
        cyclicSkel.attachPart(SvgBonePart("missing", SvgCirclePrimitive()))
        cyclicSkel.attachPart(SvgBonePart("b1", SvgRectPrimitive()))
        cyclicSkel.attachPart(SvgBonePart("b1", SvgPolygonPrimitive(listOf(Vec2f.ZERO, Vec2f.UNIT_Y))))
        cyclicSkel.attachPart(SvgBonePart("b1", SvgPathPrimitive("M 0 0 L 5 5")))
        expect(cyclicSkel.exportSvgMarkup()).toContain("<svg")

        val anim = SkeletalAnimator2D(cyclicSkel)
        anim.attachToScheduler(scheduler) // activeClip is null -> early return
        val ikT = IkTarget2D("b1", "missing", 5f, 5f)
        expect(ikT.targetX).toEqual(5f)
        expect(ikT.targetY).toEqual(5f)
        expect(ikT.bendDirection).toEqual(1f)
        expect(TwoBoneIkSolver2D.applyToBones(cyclicSkel, "b1", "missing", 5f, 5f)).toBeNull()
        val missingBoneClip = SkeletalAnimationClip2D("m", 0.5f, AnimationWrapMode.ONCE, listOf(BonePoseTrack2D("nope", floatArrayOf(0f, 1f), floatArrayOf(0f, 1f))))
        anim.play(missingBoneClip)
        anim.attachToScheduler(scheduler)
        anim.attachToScheduler(scheduler) // stops previous scheduled clip
        anim.evaluateAtProgress(0.25f)
        anim.stepTime(0.1f)

        // Math edge cases
        val q = Quat4f()
        expect(q.x).toEqual(0f); expect(q.y).toEqual(0f); expect(q.z).toEqual(0f); expect(q.w).toEqual(1f)
        val gimbalQ = Quat4f.fromAxisAngle(Vec3f(0f, 1f, 0f), (PI / 2.0).toFloat())
        expect(gimbalQ.toEulerRadians().y.isFinite()).toBe(true)
        val zeroWMat = Mat4f().apply { elements[15] = 0f }
        expect(zeroWMat.transformPoint(Vec3f(1f, 2f, 3f)).x.isFinite()).toBe(true)
        expect(SpatialTransform().rotation.w).toEqual(1f)
        expect(AffineMatrix2D().b).toEqual(0f)
        expect(Vec2f.fromAngle(0f).x).toBeCloseTo(1f, 3)

        // UiCollision2DHelper & UiStageHost & UiElementBindingModule
        expect(UiCollision2DHelper.computeAabbPenetration(0f, 0f, 10f, 10f, 20f, 20f, 10f, 10f)).toBeNull()
        expect(UiCollision2DHelper.computeAabbPenetration(0f, 0f, 10f, 10f, 8f, 1f, 10f, 10f)!!.x < 0f).toBe(true)
        expect(UiCollision2DHelper.computeAabbPenetration(0f, 0f, 10f, 10f, 1f, 8f, 10f, 10f)!!.y < 0f).toBe(true)

        val unattachedBinding = UiElementBindingModule(Container())
        unattachedBinding.syncNow()

        val stageHost = UiStageHost()
        try {
            stageHost.rootContainer.onPointerDown?.invoke(PointerEvent())
            stageHost.rootContainer.onPointerMove?.invoke(PointerEvent())
            stageHost.rootContainer.onPointerUp?.invoke(PointerEvent())
            stageHost.rootContainer.onWheel?.invoke(WheelEvent(0f, 0f, 0f, 1f))
            stageHost.rootContainer.onKeyDown?.invoke(KeyEvent("a", "KeyA"))
            stageHost.rootContainer.onKeyUp?.invoke(KeyEvent("a", "KeyA"))

            val box = Container().apply {
                style.width = CssLength.px(50)
                style.height = CssLength.px(30)
                isVisible = false
            }
            val ent = stageHost.attachComponentEntity("box", box)
            val mod = ent.getModule<UiElementBindingModule>()!!
            expect(mod.widthPx).toEqual(50)
            expect(mod.heightPx).toEqual(30)
            expect(mod.backgroundColor).toBeNull()
            expect(mod.opacity).toEqual(1.0f)
            expect(mod.useMarginPositioning).toBe(false)
            expect(mod.syncRotationAndScale).toBe(true)
            expect(mod.syncVisibility).toBe(true)
            expect(mod.svgViewportWidth).toEqual(256)
            expect(mod.svgViewportHeight).toEqual(256)
        } finally {
            stageHost.dispose()
        }
    }
}

package com.nexustools.genericui.ext.engine

import com.nexustools.genericui.component.content.ImageView
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.ext.engine.animation.AnimationClip
import com.nexustools.genericui.ext.engine.animation.AnimationWrapMode
import com.nexustools.genericui.ext.engine.animation.CubicBezierCurve
import com.nexustools.genericui.ext.engine.animation.EasingFunction
import com.nexustools.genericui.ext.engine.animation.PropertyTweenAnimation
import com.nexustools.genericui.ext.engine.animation.VBlankAnimationDriver
import com.nexustools.genericui.ext.engine.math.Mat4f
import com.nexustools.genericui.ext.engine.math.Quat4f
import com.nexustools.genericui.ext.engine.math.SpatialTransform
import com.nexustools.genericui.ext.engine.math.Vec2f
import com.nexustools.genericui.ext.engine.math.Vec3f
import com.nexustools.genericui.ext.engine.scene.EntityModule
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine.scene.GameInputState
import com.nexustools.genericui.ext.engine.scene.GameScene
import com.nexustools.genericui.ext.engine.scene.GameWorld
import com.nexustools.genericui.ext.engine.scene.InputActionMap
import com.nexustools.genericui.ext.engine.scene.SceneEntity
import com.nexustools.genericui.ext.engine.scene.StageClock
import com.nexustools.genericui.ext.engine.scene.WorldSubsystem
import com.nexustools.genericui.ext.engine.svg.HumanoidSkeleton2DFactory
import com.nexustools.genericui.ext.engine.threading.GameLogicThreadDispatcher
import com.nexustools.genericui.ext.engine.threading.GameLoopScheduler
import com.nexustools.genericui.ext.engine.threading.PlatformGameLogicThread
import com.nexustools.genericui.ext.engine.ui.UiCollision2DHelper
import com.nexustools.genericui.ext.engine.ui.UiElementBindingModule
import com.nexustools.genericui.ext.engine.ui.UiStageHost
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.gamepad.GamepadAxis
import com.nexustools.knode.gamepad.GamepadAxis2D
import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.knode.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlin.math.PI

private class NoOpWorldSubsystem : WorldSubsystem
private class NoOpEntityModule : EntityModule()

@JestSuite
val wave6EngineCoverageSuite: JestSuiteNode = jestSuite("Wave6EngineCoverageTest") {

    it("covers Mat4f, Quat4f, and SpatialTransform uncovered operations and setters") {
        val m = Mat4f()
        m.elements[0] = 5f
        m.setIdentity()
        expect(m.elements[0]).toEqual(1f)
        val t = Mat4f.translation(3f, 4f, 5f)
        m.copyFrom(t)
        val c = m.copy()
        expect(c.elements[12]).toEqual(3f)
        expect(Mat4f.IDENTITY.elements[15]).toEqual(1f)

        val q = Quat4f(1f, 2f, 3f, 4f)
        val conj = q.conjugate()
        expect(conj.x).toEqual(-1f)
        expect(conj.w).toEqual(4f)
        expect(q.dot(Quat4f.IDENTITY)).toEqual(4f)

        val st = SpatialTransform()
        st.position2D = Vec2f(11f, 22f)
        expect(st.position2D).toEqual(Vec2f(11f, 22f))
        st.scale2D = Vec2f(2f, 3f)
        expect(st.scale2D).toEqual(Vec2f(2f, 3f))
        st.eulerAnglesRad = Vec3f(0.1f, 0.2f, 0.3f)
        expect(st.eulerAnglesRad.z).toBeCloseTo(0.3f, 2)
        st.translate(1f, 2f, 3f)
        expect(st.position).toEqual(Vec3f(12f, 24f, 3f))
    }

    it("covers SceneEntity, GameScene, GameWorld, WorldSubsystem, StageClock, FixedStepAccumulator, and UiCollision2DHelper") {
        val acc = FixedStepAccumulator()
        acc.fixedStepSeconds = 0.02f
        acc.maxDeltaSeconds = 0.05f
        acc.maxFixedStepsPerTick = 1
        val steps = acc.accumulateAndStep(0.05f) {}
        expect(steps).toEqual(1)
        expect(acc.accumulatedSeconds < 0.02f).toBe(true)

        val clock = StageClock()
        expect(clock.totalElapsedSeconds).toEqual(0.0)
        clock.advanceTick(0.1f, 0.02f)
        clock.incrementFixedStep()
        clock.recordRenderFrame(4L)
        clock.reset()
        expect(clock.tickCount).toEqual(0L)
        expect(clock.fixedStepCount).toEqual(0L)
        expect(clock.frameCount).toEqual(0L)

        val scene = GameScene()
        val noopSub = NoOpWorldSubsystem()
        scene.registerSubsystem(noopSub)
        expect(scene.getSubsystem<NoOpWorldSubsystem>()).toBe(noopSub)
        expect(scene.getSubsystem<WorldSubsystem>()).toBe(noopSub)

        val parent = scene.createEntity(name = "Parent")
        val child = scene.createEntity(name = "Child", parent = parent)
        val unattachedParent = SceneEntity(name = "DetachedParent")
        val orphanChild = scene.createEntity(name = "OrphanChild", parent = unattachedParent)
        expect(orphanChild.scene).toBe(scene)

        val mod = NoOpEntityModule()
        child.addModule(mod)
        expect(child.getModule<NoOpEntityModule>()).toBe(mod)
        expect(child.findModules<NoOpEntityModule>().size).toEqual(1)
        expect(child.hasModule<NoOpEntityModule>()).toBe(true)
        expect(parent.findChildByName("Child")).toBe(child)
        expect(parent.findChildByName("Missing")).toBeNull()
        expect(scene.rootEntities.isNotEmpty()).toBe(true)

        // Move child directly to scene root
        scene.addEntity(child)
        expect(child.parent).toBeNull()
        expect(scene.removeEntity(orphanChild)).toBe(true)
        expect(scene.removeEntity(SceneEntity("NotAdded"))).toBe(false)

        // Circle entity collision
        parent.transform.setPosition2D(0f, 0f)
        child.transform.setPosition2D(5f, 0f)
        expect(UiCollision2DHelper.circleOverlapEntities(parent, 4f, child, 4f)).toBe(true)
        expect(UiCollision2DHelper.circleOverlapEntities(parent, 1f, child, 1f)).toBe(false)

        // GameWorld scene registration, switching, start/stop, dispose
        val world = GameWorld()
        val secondScene = GameScene("Level2")
        world.registerScene(secondScene)
        expect(world.getScene("Level2")).toBe(secondScene)
        world.start()
        world.loadScene("Level2")
        expect(world.activeScene).toBe(secondScene)
        world.stop()
        world.dispose()
        scene.dispose()
    }

    it("covers GameInputState string key helpers and InputActionMap pointer, stick, dpad, and 1D/2D axis bindings") {
        val input = GameInputState()
        input.notifyKeyDown("Space")
        expect(input.isKeyDown("space")).toBe(true)
        expect(input.wasKeyJustPressed("SPACE")).toBe(true)
        input.notifyKeyDown("Space") // duplicate while pressed
        input.notifyKeyUp("Space")
        expect(input.wasKeyJustReleased("space")).toBe(true)
        input.notifyKeyUp("Space") // duplicate while released

        input.gamepadManager.setSyntheticController(
            GamepadFrameSnapshot(
                playerIndex = 0,
                connected = true,
                pressedButtonsMask = GamepadButton.A.bitMask or GamepadButton.DPAD_RIGHT.bitMask,
                leftStick = GamepadAxis2D(0.5f, 0.25f),
                rightStick = GamepadAxis2D(-0.8f, 0.4f),
                leftTrigger = 0.75f
            )
        )
        input.gamepadManager.poll()

        val map = InputActionMap()
            .bindPointerButton("fire")
            .bindGamepadButton("jump", GamepadButton.A)
            .bindGamepadAxis1D("throttle", GamepadAxis.LEFT_TRIGGER, scale = 2f)
            .bindGamepadAxis2D("moveLeft", useRightStick = false, includeDpad = true)
            .bindGamepadAxis2D("lookRight", useRightStick = true, includeDpad = false)

        expect(map.isActionActive("fire", input)).toBe(false)
        expect(map.isActionActive("jump", input)).toBe(true)
        expect(map.isActionActive("throttle", input)).toBe(true)
        expect(map.isActionActive("moveLeft", input)).toBe(true)
        expect(map.isActionActive("lookRight", input)).toBe(true)
        expect(map.wasActionJustPressed("jump", input)).toBe(true)
        expect(map.wasActionJustPressed("throttle", input)).toBe(false)

        expect(map.readAxis1D("throttle", input)).toBeCloseTo(1.5f, 2)
        expect(map.readAxis1D("jump", input)).toEqual(1f)
        expect(map.readAxis1D("fire", input)).toEqual(0f)
        expect(map.readAxis1D("moveLeft", input)).toEqual(0f)

        val look = map.readAxis2D("lookRight", input)
        expect(look.x).toBeCloseTo(-0.8f, 2)
        val move = map.readAxis2D("moveLeft", input)
        expect(move.x > 0.5f).toBe(true)
    }

    it("covers CubicBezierCurve bisection fallback, AnimationClip pause/resume/reset, PropertyTweenAnimation factories, and VBlankAnimationDriver") {
        // Steep zero-derivative cubic bezier curve triggers Newton break -> bisection fallback
        val steep = CubicBezierCurve(0f, 1f, 0f, 1f)
        val s = steep.sample(0.5f)
        expect(s in 0f..1f).toBe(true)

        var lastFloat = 0f
        var lastVec2 = Vec2f.ZERO
        var lastVec3 = Vec3f.ZERO
        var lastColor = RgbaColor(0, 0, 0, 255)
        val fTween = PropertyTweenAnimation.ofFloat(1f, 0f, 10f) { lastFloat = it }
        val v2Tween = PropertyTweenAnimation.ofVec2f(1f, Vec2f.ZERO, Vec2f(4f, 8f)) { lastVec2 = it }
        val v3Tween = PropertyTweenAnimation.ofVec3f(1f, Vec3f.ZERO, Vec3f(3f, 6f, 9f)) { lastVec3 = it }
        val cTween = PropertyTweenAnimation.ofRgbaColor(1f, RgbaColor(0, 0, 0, 255), RgbaColor(200, 100, 50, 255)) { lastColor = it }

        val driver = VBlankAnimationDriver()
        val postCalls = mutableListOf<Long>()
        val listener: (Long, Float, Double) -> Unit = { idx, _, _ -> postCalls.add(idx) }
        driver.addPostEvaluateListener(listener)
        driver.scheduler.play(fTween, startTimestampMs = 0.0)
        driver.scheduler.play(v2Tween, startTimestampMs = 0.0)
        driver.scheduler.play(v3Tween, startTimestampMs = 0.0)
        driver.scheduler.play(cTween, startTimestampMs = 0.0)

        driver.onBeforeFramePresent(1L, 500.0)
        expect(lastFloat).toBeCloseTo(5f, 2)
        expect(lastVec2.x).toBeCloseTo(2f, 2)
        expect(lastVec3.z).toBeCloseTo(4.5f, 2)
        expect(lastColor.r).toEqual(100)

        fTween.pause(500.0)
        fTween.pause(600.0)
        fTween.resume(700.0)
        fTween.resume(750.0)
        fTween.resetPlayback()
        expect(fTween.isFinished).toBe(false)
        expect(fTween.lastRawProgress).toEqual(0f)

        // Default AnimationClip subclass checking defaults
        val customClip = object : AnimationClip(durationSeconds = 0.5f) {
            override fun applyShapedProgress(shapedProgress: Float, rawProgress: Float) {}
        }
        customClip.evaluateAtVBlank(0.0)
        customClip.evaluateAtVBlank(1000.0)
        expect(customClip.isFinished).toBe(true)

        driver.removePostEvaluateListener(listener)
        driver.onBeforeFramePresent(2L, 1000.0)
        expect(postCalls).toEqual(listOf(1L))
        driver.unbind()
    }

    it("covers UiElementBindingModule SVG encoding, UiStageHost, GameLoopScheduler, and GameLogicThreadDispatcher") {
        val skel = HumanoidSkeleton2DFactory.create()
        val img = ImageView()
        val host = UiStageHost()
        val entity = host.attachComponentEntity("SvgHero", img, x = 5f, y = 10f, widthPx = 64, heightPx = 64)
        val binding = entity.getModule<UiElementBindingModule>()!!
        binding.skeleton2D = skel
        binding.syncNow()
        expect(img.sourceUrl?.contains("%3Csvg") == true).toBe(true)
        expect(binding.uiSyncCount >= 2L).toBe(true)

        val dispatcher = GameLogicThreadDispatcher.shared
        expect(dispatcher.isOnGameLogicThread()).toBe(false)
        val postDeferred = CompletableDeferred<Boolean>()
        dispatcher.post {
            postDeferred.complete(dispatcher.isOnGameLogicThread())
        }
        expect(postDeferred.await()).toBe(true)

        val delayDeferred = CompletableDeferred<Boolean>()
        dispatcher.postDelayed(10L) {
            delayDeferred.complete(dispatcher.isOnGameLogicThread())
        }
        expect(delayDeferred.await()).toBe(true)

        val launchDeferred = CompletableDeferred<Boolean>()
        dispatcher.launchOnGameLogic {
            launchDeferred.complete(dispatcher.isOnGameLogicThread())
        }
        expect(launchDeferred.await()).toBe(true)

        host.start()
        expect(host.scheduler.isRunning).toBe(true)
        // Idempotent second start()
        host.start()
        var attempts = 0
        while (host.scheduler.totalLogicTicks < 2L && attempts < 50) {
            delay(15L)
            attempts++
        }
        expect(host.scheduler.totalLogicTicks >= 1L).toBe(true)
        host.scheduler.pause()
        expect(host.scheduler.isPaused).toBe(true)
        host.scheduler.resume()
        expect(host.scheduler.isPaused).toBe(false)
        host.stop()

        val defaultScheduler = GameLoopScheduler(host.scene)
        defaultScheduler.stepAsyncTickOnLogicThread(0.016f)
        delay(30L)
        host.dispose()
        PlatformGameLogicThread.shutdown()
    }
}

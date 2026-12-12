package com.nexustools.genericui.ext.engine

import com.nexustools.genericui.component.content.ImageView
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.engine.animation.AnimationScheduler
import com.nexustools.genericui.ext.engine.animation.AnimationTimelineGroup
import com.nexustools.genericui.ext.engine.animation.AnimationWrapMode
import com.nexustools.genericui.ext.engine.animation.CubicBezierCurve
import com.nexustools.genericui.ext.engine.animation.PropertyTweenAnimation
import com.nexustools.genericui.ext.engine.animation.TimelinePlaybackMode
import com.nexustools.genericui.ext.engine.animation.VBlankAnimationDriver
import com.nexustools.genericui.ext.engine.math.AffineMatrix2D
import com.nexustools.genericui.ext.engine.math.Quat4f
import com.nexustools.genericui.ext.engine.math.SpatialTransform
import com.nexustools.genericui.ext.engine.math.Vec2f
import com.nexustools.genericui.ext.engine.res.RC
import com.nexustools.genericui.ext.engine.res.Resource
import com.nexustools.genericui.ext.engine.scene.EntityModule
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine.scene.GameInputState
import com.nexustools.genericui.ext.engine.scene.GameScene
import com.nexustools.genericui.ext.engine.scene.InputActionMap
import com.nexustools.genericui.ext.engine.scene.SceneEntity
import com.nexustools.genericui.ext.engine.scene.WorldSubsystem
import com.nexustools.genericui.ext.engine.svg.Bone2D
import com.nexustools.genericui.ext.engine.svg.SkeletalAnimator2D
import com.nexustools.genericui.ext.engine.svg.Skeleton2D
import com.nexustools.genericui.ext.engine.svg.SvgBonePart
import com.nexustools.genericui.ext.engine.svg.SvgCirclePrimitive
import com.nexustools.genericui.ext.engine.svg.SvgRectPrimitive
import com.nexustools.genericui.ext.engine.ui.UiElementBindingModule
import com.nexustools.genericui.ext.engine.ui.UiStageHost
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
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

private class W10EntityModule : EntityModule()

private class W10NoOpSubsystem : WorldSubsystem

@JestSuite
val wave10GameEngineSuite: JestSuiteNode = jestSuite("Wave10GameEngineTest") {

    it("covers CubicBezierCurve bisection, AnimationClip/Scheduler/TimelineGroup/VBlankDriver, InputActionMap, ECS, SVG, UiStageHost, Extension, and RC/Resource", timeoutMs = 15_000L) {
        // GameEngineExtension lifecycle hook when unregistered
        GameEngineExtension.ensureStyleSheetRegistered()
        ThemeStyleSheetRegistry.unregisterCompiledThemeStyleSheet(GameEngineExtension.DEFAULT_STYLE_MODULE_ID)
        val app = Application()
        GenericUiExtensionRegistry.dispatchAppPrepared(app, GenericUiAppDescriptor())
        expect(ThemeStyleSheetRegistry.getCompiledThemeEntries().any { it.first == GameEngineExtension.DEFAULT_STYLE_MODULE_ID }).toBe(true)
        app.dispose()

        // CubicBezierCurve bisection fallback (derivative < 1e-6 at x=0.5002f with x1=1, x2=0)
        val steepCurve = CubicBezierCurve(1f, 0f, 0f, 1f)
        val sampled = steepCurve.sample(0.5002f)
        expect(sampled > 0f && sampled < 1f).toBe(true)

        // PropertyTweenAnimation default args, AnimationClip pause/resume default args, AnimationScheduler, TimelineGroup ping-pong rewind
        var tweenVal = 0f
        val tween = PropertyTweenAnimation(
            durationSeconds = 1.0f,
            startValue = 0f,
            endValue = 10f,
            interpolator = { a, b, t -> a + (b - a) * t }
        ) { tweenVal = it }
        tween.pause()
        tween.pause(10.0)
        tween.resume()
        tween.resume(20.0)
        expect(tween.startTimestampMs).toBeNull()
        expect(tween.isFinished).toBe(false)
        expect(tween.lastShapedProgress).toEqual(0f)

        val scheduler = AnimationScheduler()
        expect(scheduler.lastEvaluatedTimestampMs).toEqual(0.0)
        val c1 = PropertyTweenAnimation.ofFloat(0.5f, 0f, 1f) {}
        val c2 = PropertyTweenAnimation.ofFloat(0.5f, 0f, 1f) {}
        val group = AnimationTimelineGroup(
            mode = TimelinePlaybackMode.SEQUENTIAL,
            children = listOf(c1, c2),
            wrapMode = AnimationWrapMode.PING_PONG
        )
        scheduler.play(group, startTimestampMs = 0.0)
        scheduler.evaluateAtVBlank(1L, 800.0) // into second child
        scheduler.evaluateAtVBlank(2L, 1200.0) // ping-pong back into first child -> resets second child (lines 40-41)
        scheduler.playLambda(0.1f) {}
        scheduler.stopAll()
        expect(scheduler.activeClipCount).toEqual(0)

        // VBlankAnimationDriver: evaluatedFrameCount, NaN timestamp fallback, repeated bindToComponent
        val vblank = VBlankAnimationDriver(scheduler)
        expect(vblank.evaluatedFrameCount).toEqual(0L)
        val box = Container()
        vblank.bindToComponent(box)
        vblank.bindToComponent(box) // same component -> syncComponentNativeHook()
        vblank.onBeforeFramePresent(1L, Double.NaN)
        expect(vblank.evaluatedFrameCount).toEqual(1L)

        // InputActionMap missing branches
        val gamepadMgr = GamepadManager()
        gamepadMgr.setSyntheticController(
            GamepadFrameSnapshot(
                playerIndex = 0,
                connected = true,
                profile = ControllerHardwareProfile.XBOX_ONE_SERIES,
                pressedButtonsMask = GamepadButton.DPAD_RIGHT.bitMask or GamepadButton.A.bitMask,
                justPressedButtonsMask = GamepadButton.A.bitMask,
                leftStick = GamepadAxis2D.ZERO,
                rightStick = GamepadAxis2D.ZERO,
                leftTrigger = 0.6f
            )
        )
        gamepadMgr.poll()
        val inputState = GameInputState(gamepadManager = gamepadMgr)
        val actionMap = InputActionMap()
            .bindGamepadAxis2D("move") // default args
            .bindGamepadButton("jump", GamepadButton.A)
            .bindGamepadAxis1D("throttle", GamepadAxis.LEFT_TRIGGER)
            .bindKey("fire", "Space")
        inputState.notifyKeyDown(com.nexustools.genericui.event.KeyEvent(key = "Space", code = "Space"))
        expect(actionMap.isActionActive("move", inputState)).toBe(true)
        expect(actionMap.wasActionJustPressed("jump", inputState)).toBe(true)
        expect(actionMap.readAxis1D("fire", inputState)).toEqual(1f)
        expect(actionMap.readAxis1D("throttle", inputState) > 0.5f).toBe(true)
        expect(actionMap.readAxis2D("fire", inputState)).toEqual(Vec2f.ZERO)

        // SceneEntity, EntityModule, WorldSubsystem, GameScene
        val scene = GameScene("W10Scene")
        val noOpSub = W10NoOpSubsystem()
        scene.registerSubsystem(noOpSub)
        expect(scene.getSubsystem<W10NoOpSubsystem>()).toBe(noOpSub)
        expect(scene.getSubsystem<W10NoOpSubsystem>() != null).toBe(true)
        scene.stepLogicTick(1f / 60f, FixedStepAccumulator())
        scene.renderAtVBlank(1L, 1f / 60f, 16.0)

        val defaultEntity = scene.createEntity()
        val bareEntity = SceneEntity()
        expect(bareEntity.parent).toBeNull()
        expect(bareEntity.scene).toBeNull()
        val mod = W10EntityModule()
        defaultEntity.addModule(mod)
        expect(mod.entity).toBe(defaultEntity)
        expect(mod.transform).toBe(defaultEntity.transform)
        expect(mod.scene).toBe(scene)
        expect(defaultEntity.hasModule<W10EntityModule>()).toBe(true)
        expect(defaultEntity.findModules<W10EntityModule>().size).toEqual(1)
        expect(defaultEntity.getModule<W10EntityModule>()).toBe(mod)

        // Skeleton2D, SvgRectPrimitive, SvgCirclePrimitive, SkeletalAnimator2D
        val rectShape = SvgRectPrimitive(cornerRadius = 0f)
        expect(rectShape.toSvgElementXml("#ffffff", null, 1f)).toContain("stroke=\"none\"")
        val circleShape = SvgCirclePrimitive()
        expect(circleShape.toSvgElementXml("#ffffff", null, 1f)).toContain("stroke=\"none\"")
        val bone = Bone2D(name = "root", lengthPx = 20f)
        val skeleton = Skeleton2D(listOf(bone))
        expect(skeleton.orderedBones.size).toEqual(1)
        expect(skeleton.bones.size).toEqual(1)
        skeleton.attachPart(SvgBonePart(boneName = "root", primitive = rectShape))
        expect(skeleton.exportSvgMarkup()).toContain("<svg")
        skeleton.clearParts()
        expect(skeleton.parts.isEmpty()).toBe(true)

        val animator = SkeletalAnimator2D(skeleton)
        expect(animator.activeClip).toBeNull()
        val ik = animator.setIkTarget("root", "root", 10f, 10f)
        expect(ik.weight).toEqual(1f)
        animator.attachToScheduler(scheduler)

        // Math helpers
        val v = Vec2f(3f, 4f)
        expect(v.toString().isNotEmpty()).toBe(true)
        expect(Quat4f.IDENTITY.w).toEqual(1f)
        val sp = SpatialTransform()
        sp.setPosition2D(1f, 2f)
        sp.translate(1f, 2f)
        expect(AffineMatrix2D.fromTRS(1f, 2f).tx).toEqual(1f)

        // UiStageHost & UiElementBindingModule
        val host = UiStageHost(scene = scene)
        val img = ImageView()
        val boundEnt = host.attachComponentEntity("imgEnt", img)
        val bindingMod = boundEnt.getModule<UiElementBindingModule>()!!
        expect(bindingMod.lastSyncExecutedOnUiThread).toBe(true)
        val win = Window("W10EngineWin")
        expect(host.mountInWindow(win)).toBe(host)
        host.dispose()

        // Generated RC / Resource accessors
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0B01, ResourceType.STRING, "w10_eng_str")
        val rawId = ResourceID(0x709F0B02, ResourceType.RAW, "w10_eng_raw")
        expect(Resource.getString(strId)).toEqual("w10_eng_str")
        expect(RC.getString(strId)).toEqual("w10_eng_str")
        expect(RC.getString(strId, "arg1")).toEqual("w10_eng_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(rawId.getUrl()).toEqual(Resource.getUrl(rawId))
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}

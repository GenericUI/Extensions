package com.nexustools.genericui.ext.engine.scene

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.engine.math.SpatialTransform
import com.nexustools.genericui.ext.engine.math.Vec2f
import com.nexustools.genericui.ext.engine.math.Vec3f
import com.nexustools.genericui.ext.engine.ui.UiCollision2DHelper
import com.nexustools.knode.gamepad.GamepadAxis
import com.nexustools.knode.gamepad.GamepadAxis2D
import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.knode.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI

private class RecordingBehavior : EntityBehavior() {
    var starts = 0
    var fixedSteps = 0
    var ticks = 0
    var lateTicks = 0
    var vblanks = 0
    var disposed = false

    override fun onStart() { starts++ }
    override fun onFixedStep(fixedDeltaSeconds: Float) { fixedSteps++ }
    override fun onTick(deltaSeconds: Float) { ticks++ }
    override fun onLateTick(deltaSeconds: Float) { lateTicks++ }
    override fun onRenderVBlank(frameNumber: Long, deltaSeconds: Float, timestampMs: Double) { vblanks++ }
    override fun onDispose() { disposed = true }
}

private class RecordingSubsystem : WorldSubsystem {
    var attached = false
    var detached = false
    var fixedSteps = 0
    var ticks = 0
    var lateTicks = 0
    var vblanks = 0
    var disposed = false

    override fun onAttach(scene: GameScene) { attached = true }
    override fun onDetach(scene: GameScene) { detached = true }
    override fun onFixedStep(fixedDeltaSeconds: Float) { fixedSteps++ }
    override fun onTick(deltaSeconds: Float) { ticks++ }
    override fun onLateTick(deltaSeconds: Float) { lateTicks++ }
    override fun onRenderVBlank(frameNumber: Long, deltaSeconds: Float, timestampMs: Double) { vblanks++ }
    override fun onDispose() { disposed = true }
}

@JestSuite
val sceneHierarchyEcsAndInputSuite: JestSuiteNode = jestSuite("SceneHierarchyEcsAndInputTest") {

    it("sceneEntityHierarchyWorldTransformsModulesAndTemplatesWork") {
        val scene = GameScene("TestScene")
        val parent = scene.createEntity(name = "Parent", tag = "Group")
        parent.transform.setPosition(10f, 5f, 0f).setRotation2D((PI / 2.0).toFloat())

        val child = scene.createEntity(name = "Child", tag = "Unit", parent = parent)
        child.transform.setPosition(2f, 0f, 0f)
        child.tagAndLayer.setLayer(3, true)
        child.tagAndLayer.setLayer(99, true) // out of bounds safely ignored
        expect(child.tagAndLayer.hasLayer(3)).toBe(true)
        expect(child.tagAndLayer.hasLayer(-1)).toBe(false)
        expect(scene.findEntitiesByLayerMask(1 shl 3)).toEqual(listOf(child))
        expect(scene.findEntitiesByTag("Unit")).toEqual(listOf(child))
        expect(scene.findEntityByName("Child")).toBe(child)

        // Self-child is ignored
        parent.addChild(parent)
        expect(parent.children.size).toEqual(1)

        // World matrix & world affine 2D combine parent + child transforms
        val worldPt3 = child.worldMatrix4().transformPoint(Vec3f.ZERO)
        expect(worldPt3.x).toBeCloseTo(10f, 3)
        expect(worldPt3.y).toBeCloseTo(7f, 3)
        val worldPt2 = child.worldAffine2D().transformPoint(Vec2f.ZERO)
        expect(worldPt2.x).toBeCloseTo(10f, 3)
        expect(worldPt2.y).toBeCloseTo(7f, 3)

        expect(parent.findChildByName("Child", recursive = false)).toBe(child)

        // Module attach/reattach/remove
        val mod = RecordingBehavior()
        child.addModule(mod)
        expect(child.hasModule<RecordingBehavior>()).toBe(true)
        expect(child.findModules<RecordingBehavior>().size).toEqual(1)
        // Moving module to parent detaches from child
        parent.addModule(mod)
        expect(child.hasModule<RecordingBehavior>()).toBe(false)
        expect(parent.hasModule<RecordingBehavior>()).toBe(true)
        expect(parent.removeModule(mod)).toBe(true)
        expect(parent.removeModule(mod)).toBe(false)

        // EntityTemplate spawn
        val template = EntityTemplate(
            name = "Enemy",
            tagAndLayer = TagAndLayerMask("Enemy", 1 shl 2),
            defaultTransform = SpatialTransform(Vec3f(1f, 2f, 3f)),
            moduleFactories = listOf { RecordingBehavior() },
            customizer = { it.name = "${it.name}_Customized" }
        )
        val spawned = template.spawn(scene) { transform.translate(4f, 0f, 0f) }
        expect(spawned.name).toEqual("Enemy_Customized")
        expect(spawned.transform.position).toEqual(Vec3f(5f, 2f, 3f))
        expect(spawned.hasModule<RecordingBehavior>()).toBe(true)

        expect(scene.removeEntity(spawned)).toBe(true)
        expect(scene.removeEntity(spawned)).toBe(false)
        scene.dispose()
    }

    it("ecsLifecyclePausedClockSubsystemsEventChannelAndGameWorldErrorsWork") {
        val scene = GameScene("Main")
        val sub = scene.registerSubsystem(RecordingSubsystem())
        expect(sub.attached).toBe(true)
        expect(scene.getSubsystem<RecordingSubsystem>()).toBe(sub)

        val entity = scene.createEntity("Actor")
        val behavior = entity.addModule(RecordingBehavior())
        val inactive = scene.createEntity("Inactive")
        inactive.isActive = false
        val inactiveBehavior = inactive.addModule(RecordingBehavior())

        val acc = FixedStepAccumulator(fixedStepSeconds = 1f / 60f, maxDeltaSeconds = 0.05f, maxFixedStepsPerTick = 2)
        scene.stepLogicTick(1f / 30f, acc)
        expect(behavior.starts).toEqual(1)
        expect(behavior.fixedSteps).toEqual(2)
        expect(behavior.ticks).toEqual(1)
        expect(behavior.lateTicks).toEqual(1)
        expect(sub.fixedSteps).toEqual(2)
        expect(sub.ticks).toEqual(1)
        expect(sub.lateTicks).toEqual(1)
        expect(inactiveBehavior.ticks).toEqual(0)

        // Paused clock skips stepLogicTick
        scene.clock.paused = true
        scene.stepLogicTick(1f / 30f, acc)
        expect(behavior.ticks).toEqual(1)
        scene.clock.paused = false
        scene.clock.timeScale = 2f

        // VBlank dispatch
        scene.renderAtVBlank(1L, 1f / 60f, 16.0)
        expect(behavior.vblanks).toEqual(1)
        expect(sub.vblanks).toEqual(1)
        expect(scene.clock.frameCount).toEqual(1L)

        // EventChannel publish/subscribe/unsubscribe
        val received = mutableListOf<String>()
        val unsub = scene.events.subscribe { if (it is String) received.add(it) }
        expect(scene.events.subscriberCount).toEqual(1)
        scene.events.publish("hello")
        unsub()
        scene.events.publish("ignored")
        expect(received).toEqual(listOf("hello"))

        // GameWorld scene switching & missing scene error
        val world = GameWorld(initialScene = scene)
        val second = GameScene("Second")
        world.registerScene(second)
        expect(world.getScene("Second")).toBe(second)
        expect(world.loadScene("Second")).toBe(second)
        expect(world.activeScene).toBe(second)
        expect { world.loadScene("NonExistent") }.toThrow(IllegalArgumentException::class)

        expect(scene.unregisterSubsystem(sub)).toBe(true)
        expect(sub.detached).toBe(true)
        world.dispose()
        expect(behavior.disposed).toBe(true)
    }

    it("gameInputStateActionMapAndUiCollision2DHelperCoverAllPaths") {
        val state = GameInputState()
        val actionMap = InputActionMap()
            .bindKey("jump", "Space")
            .bindPointerButton("shoot", 0)
            .bindGamepadButton("jump", GamepadButton.A)
            .bindGamepadAxis1D("brake", GamepadAxis.LEFT_TRIGGER, scale = 2f)
            .bindGamepadAxis2D("move", useRightStick = false, includeDpad = true)

        state.notifyKeyDown(KeyEvent(key = " ", code = "Space"))
        state.notifyPointerDown(PointerEvent(x = 12f, y = 34f, button = 0))
        state.notifyWheel(WheelEvent(x = 12f, y = 34f, deltaX = 1f, deltaY = -2f))

        expect(state.isKeyDown("space")).toBe(true)
        expect(state.wasKeyJustPressed("SPACE")).toBe(true)
        expect(state.isPointerButtonDown(0)).toBe(true)
        expect(state.wasPointerButtonJustPressed(0)).toBe(true)
        expect(state.pointerPosition).toEqual(Vec2f(12f, 34f))
        expect(state.wheelDelta).toEqual(Vec2f(1f, -2f))
        expect(actionMap.isActionActive("jump", state)).toBe(true)
        expect(actionMap.wasActionJustPressed("shoot", state)).toBe(true)

        state.beginNextTick()
        expect(state.wasKeyJustPressed("Space")).toBe(false)
        expect(state.wheelDelta).toEqual(Vec2f.ZERO)

        state.notifyKeyUp(KeyEvent(key = " ", code = "Space"))
        state.notifyPointerMove(PointerEvent(x = 50f, y = 60f))
        state.notifyPointerUp(PointerEvent(x = 50f, y = 60f, button = 0))
        expect(state.wasKeyJustReleased("Space")).toBe(true)
        expect(state.wasPointerButtonJustReleased(0)).toBe(true)
        expect(state.pointerPosition).toEqual(Vec2f(50f, 60f))

        // Combined left stick + dpad vector > 1.0 normalizes cleanly
        state.gamepadManager.setSyntheticController(
            GamepadFrameSnapshot(
                playerIndex = 0,
                connected = true,
                pressedButtonsMask = GamepadButton.DPAD_RIGHT.bitMask,
                leftStick = GamepadAxis2D(1f, 0f),
                leftTrigger = 0.5f
            )
        )
        state.gamepadManager.pollAll()
        expect(actionMap.readAxis1D("brake", state)).toBeCloseTo(1.0f, 3)
        expect(actionMap.readAxis2D("move", state).length()).toBeCloseTo(1f, 4)

        actionMap.clearBindings("jump")
        expect(actionMap.isActionActive("jump", state)).toBe(false)
        state.reset()
        expect(state.isKeyDown("Space")).toBe(false)

        // UiCollision2DHelper
        expect(UiCollision2DHelper.circleOverlap(0f, 0f, 5f, 8f, 0f, 4f)).toBe(true)
        expect(UiCollision2DHelper.circleOverlap(0f, 0f, 2f, 8f, 0f, 2f)).toBe(false)
        expect(UiCollision2DHelper.pointInAabb(5f, 5f, 0f, 0f, 10f, 10f)).toBe(true)
        expect(UiCollision2DHelper.pointInAabb(15f, 5f, 0f, 0f, 10f, 10f)).toBe(false)
        val mtvY = UiCollision2DHelper.computeAabbPenetration(0f, 15f, 20f, 20f, 0f, 0f, 20f, 20f)
        expect(mtvY).toEqual(Vec2f(0f, 5f))
        expect(UiCollision2DHelper.computeAabbPenetration(0f, 0f, 5f, 5f, 50f, 50f, 5f, 5f)).toBeNull()
    }
}

package com.nexustools.genericui.ext.engine.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.ext.engine.animation.EasingFunction
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine.scene.WorldSubsystem
import com.nexustools.knode.gamepad.GamepadAxis
import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.knode.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class DslTestSubsystem : WorldSubsystem {
    var ticks = 0
    override fun onTick(deltaSeconds: Float) { ticks++ }
}

@JestSuite
val gameEngineDslSuite: JestSuiteNode = jestSuite("GameEngineDslTest") {

    it("engineDslBuildsSceneEntitiesUiStageHostSkeletonAndGamepadBindings") {
        val root = Container()
        val label = Label("Player")
        var startsObserved = 0
        var fixedObserved = 0
        var ticksObserved = 0
        var lateObserved = 0
        var vblankObserved = 0
        var animProgress = 0f
        val sub = DslTestSubsystem()

        val host = root.uiStageHost(name = "DslScene", autoStart = false, id = "stage-host", classes = "stage-cls") {
            subsystem(sub)
            gamepadBindings {
                button("fire", GamepadButton.A)
                axis1D("throttle", GamepadAxis.RIGHT_TRIGGER)
                axis2D("steer")
                key("fire", "Enter")
                pointerButton("fire", 0)
            }

            animateLambda(durationSeconds = 1f, curve = EasingFunction.LINEAR) { p ->
                animProgress = p
            }

            entity(name = "Hero", tag = "Player") {
                position2D(120f, 80f)
                position(120f, 80f, 5f)
                rotation2DRad(0.25f)
                scale2D(1.5f)
                val rig = skeleton2D(rootOffsetX = 10f, rootOffsetY = 20f) {
                    bone("root", lengthPx = 20f)
                    bone("arm", parentName = "root", lengthPx = 18f)
                }
                expect(rig.getBone("arm")).toBeNotNull()
                uiBinding(label, skeleton2D = rig)
                child("Weapon", tag = "Item") {
                    position2D(10f, 0f)
                }
                behavior {
                    onStart { startsObserved++ }
                    onFixedStep { fixedObserved++ }
                    onTick { ticksObserved++ }
                    onLateTick { lateObserved++ }
                    onRenderVBlank { _, _, _ -> vblankObserved++ }
                }
            }
        }

        expect(host.rootContainer.id).toEqual("stage-host")
        expect(host.rootContainer.hasClass("stage-cls")).toBe(true)

        host.scene.gamepadManager.setSyntheticController(
            GamepadFrameSnapshot(
                playerIndex = 0,
                connected = true,
                pressedButtonsMask = GamepadButton.A.bitMask,
                rightTrigger = 0.6f
            )
        )
        host.scene.stepLogicTick(1f / 60f, FixedStepAccumulator(1f / 60f))
        host.stepVBlankFrame(1L, 0.0)
        host.stepVBlankFrame(2L, 500.0)

        expect(startsObserved).toEqual(1)
        expect(fixedObserved).toEqual(1)
        expect(ticksObserved).toEqual(1)
        expect(lateObserved).toEqual(1)
        expect(vblankObserved).toEqual(2)
        expect(sub.ticks).toEqual(1)
        expect(host.scene.actionMap.isActionActive("fire", host.scene.input)).toBe(true)
        expect(host.scene.actionMap.readAxis1D("throttle", host.scene.input)).toBeCloseTo(0.6f, 3)
        expect(animProgress).toBeCloseTo(0.5f, 2)
        expect(root.children.size).toEqual(1)
        host.dispose()

        // Standalone stageScene + skeleton2D + GameScene.gamepadBindings + AnimationScheduler.animateLambda
        val standalone = stageScene("Standalone")
        standalone.gamepadBindings { key("ok", "Enter") }
        var pVal = 0f
        standalone.animations.animateLambda(0.5f) { pVal = it }
        standalone.renderAtVBlank(1L, 0f, 0.0)
        standalone.renderAtVBlank(2L, 0.25f, 250.0)
        expect(pVal).toBeCloseTo(0.5f, 2)
        val sk = skeleton2D { bone("spine", lengthPx = 30f) }
        expect(sk.getBone("spine")).toBeNotNull()
        standalone.dispose()
    }
}

package com.nexustools.genericui.ext.engine.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.ext.engine.animation.EasingFunction
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.gamepad.GamepadAxis
import com.nexustools.genericui.ext.gamepad.GamepadButton
import com.nexustools.genericui.ext.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val gameEngineDslSuite: JestSuiteNode = jestSuite("GameEngineDslTest") {

    it("engineDslBuildsSceneEntitiesUiStageHostSkeletonAndGamepadBindings") {

        val root = Container()
        val label = Label("Player")
        var ticksObserved = 0
        var animProgress = 0f

        val host = root.uiStageHost(name = "DslScene", autoStart = false) {
            gamepadBindings {
                button("fire", GamepadButton.A)
                axis1D("throttle", GamepadAxis.RIGHT_TRIGGER)
                axis2D("steer")
                key("fire", "Enter")
            }

            animateLambda(durationSeconds = 1f, curve = EasingFunction.LINEAR) { p ->
                animProgress = p
            }

            entity(name = "Hero", tag = "Player") {
                position2D(120f, 80f)
                val rig = skeleton2D {
                    bone("root", lengthPx = 20f)
                    bone("arm", parentName = "root", lengthPx = 18f)
                }
                expect(rig.getBone("arm")).toBeNotNull()
                uiBinding(label, skeleton2D = rig)
                behavior {
                    onTick { _ ->
                        ticksObserved++
                    }
                }
            }
        }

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

        expect(ticksObserved).toEqual(1)
        expect(host.scene.actionMap.isActionActive("fire", host.scene.input)).toBe(true)
        expect(kotlin.math.abs((host.scene.actionMap.readAxis1D("throttle", host.scene.input)) - (0.6f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((animProgress) - (0.5f)) <= (0.02f)).toBe(true)
        expect(root.children.size).toEqual(1)
        host.dispose()

    }
}

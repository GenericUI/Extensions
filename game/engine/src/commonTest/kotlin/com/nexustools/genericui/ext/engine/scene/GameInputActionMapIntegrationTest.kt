package com.nexustools.genericui.ext.engine.scene

import com.nexustools.genericui.ext.gamepad.ControllerHardwareProfile
import com.nexustools.genericui.ext.gamepad.GamepadAxis
import com.nexustools.genericui.ext.gamepad.GamepadAxis2D
import com.nexustools.genericui.ext.gamepad.GamepadButton
import com.nexustools.genericui.ext.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val gameInputActionMapIntegrationSuite: JestSuiteNode = jestSuite("GameInputActionMapIntegrationTest") {

    it("actionMapReadsXboxDualSenseAndSwitchInputsInsideGameSceneTick") {

        val scene = GameScene("InputIntegration")
        scene.actionMap
            .bindKey("jump", "Space")
            .bindGamepadButton("jump", GamepadButton.A)
            .bindGamepadAxis2D("move", useRightStick = false, includeDpad = true)
            .bindGamepadAxis1D("accelerate", GamepadAxis.RIGHT_TRIGGER)

        // Inject synthetic DualSense Cross press (canonical A) + right trigger + left stick right
        scene.gamepadManager.setSyntheticController(
            GamepadFrameSnapshot(
                playerIndex = 0,
                connected = true,
                deviceName = "DualSense Wireless Controller",
                profile = ControllerHardwareProfile.PLAYSTATION_DUALSENSE,
                pressedButtonsMask = GamepadButton.A.bitMask,
                leftStick = GamepadAxis2D(0.75f, 0f),
                rightTrigger = 0.85f
            )
        )
        val acc = FixedStepAccumulator(fixedStepSeconds = 1f / 60f)
        scene.stepLogicTick(1f / 60f, acc)

        expect(scene.actionMap.isActionActive("jump", scene.input)).toBe(true)
        expect(scene.actionMap.wasActionJustPressed("jump", scene.input)).toBe(true)
        expect(kotlin.math.abs((scene.actionMap.readAxis1D("accelerate", scene.input)) - (0.85f)) <= (1e-4f)).toBe(true)
        expect(kotlin.math.abs((scene.actionMap.readAxis2D("move", scene.input).x) - (0.75f)) <= (1e-4f)).toBe(true)

        // Release on next tick -> no longer active or justPressed
        scene.gamepadManager.setSyntheticController(
            GamepadFrameSnapshot(
                playerIndex = 0,
                connected = true,
                deviceName = "DualSense Wireless Controller",
                profile = ControllerHardwareProfile.PLAYSTATION_DUALSENSE
            )
        )
        scene.stepLogicTick(1f / 60f, acc)
        expect(scene.actionMap.isActionActive("jump", scene.input)).toBe(false)
        expect(scene.actionMap.wasActionJustPressed("jump", scene.input)).toBe(false)

    }
}

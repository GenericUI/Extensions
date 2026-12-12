package com.nexustools.genericui.ext.engine2d.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.gamepad.GamepadAxis
import com.nexustools.genericui.ext.gamepad.GamepadButton
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val game2DDslDepthSuite: JestSuiteNode = jestSuite("Game2DDslDepthTest") {

    it("coversAllDefaultOverloadsAndScopesInGame2DDsl", timeoutMs = 15_000L) {
        val root = Container()
        val bareHost = root.game2DCanvas() // all defaults including id=null, classes=null, block=null
        expect(bareHost.canvas.id).toBeNull()
        bareHost.dispose()

        var stepRan = false
        val fullHost = root.game2DCanvas(autoStart = true) {
            physics2D() // default gravity, debugDraw=false, block=null
            gamepadBindings {
                button("act", GamepadButton.A)
                axis1D("trig", GamepadAxis.LEFT_TRIGGER)
            }
            animateLambda(durationSeconds = 0.5f) {
                stepRan = true
            }
            entity() // default name/tag/block
            entity("DefaultsEntity") {
                camera2D() // all defaults, null block
                sprite2D() // all defaults, null block
                rigidBody2D() // all defaults, null block
                boxCollider2D(width = 10f, height = 10f) // default density/friction/restitution/isSensor
                circleCollider2D(radius = 5f) // default density/friction/restitution/isSensor
                svgCharacter2D() // all defaults, null block
                particles2D() // all defaults, null block
                tilemap2D(columns = 3, rows = 3) // default tileWidth/tileHeight, null block
            }
        }
        fullHost.stop()

        fullHost.scene.stepLogicTick(1f / 60f, FixedStepAccumulator(1f / 60f))
        fullHost.stepVBlank(0.0)
        fullHost.stepVBlank(250.0)
        expect(stepRan).toBe(true)
        expect(fullHost.scene.rootEntities.size).toEqual(2)
        fullHost.dispose()

        val defaultDebugCanvas = root.box2dDebugCanvas()
        expect(defaultDebugCanvas.id).toBeNull()
        defaultDebugCanvas.dispatchVBlankFrame(16.0)
    }
}

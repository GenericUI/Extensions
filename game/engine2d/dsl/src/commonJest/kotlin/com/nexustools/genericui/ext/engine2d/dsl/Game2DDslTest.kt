package com.nexustools.genericui.ext.engine2d.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.ext.box2d.BodyType2D
import com.nexustools.genericui.ext.box2d.Vec2
import com.nexustools.genericui.ext.box2d.dsl.world2D
import com.nexustools.genericui.ext.engine.dsl.stageScene
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine2d.ParticleEmitter2DModule
import com.nexustools.genericui.ext.engine2d.Sprite2DModule
import com.nexustools.genericui.ext.engine2d.SvgCharacter2DModule
import com.nexustools.genericui.ext.engine2d.Tilemap2DModule
import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val game2DDslSuite: JestSuiteNode = jestSuite("Game2DDslTest") {

    it("game2DCanvasDslComposesPhysicsSpritesSvgCharactersParticlesTilemapAndBindings", timeoutMs = 15_000L) {
        val root = Container()
        var progressObserved = 0f

        val host = root.game2DCanvas(
            width = 320,
            height = 240,
            autoStart = false,
            id = "g2d-canvas",
            classes = "game-2d"
        ) {
            clearColor = RgbaColor(20, 20, 30, 255)
            expect(clearColor).toEqual(RgbaColor(20, 20, 30, 255))
            physics2D(debugDraw = true)
            gamepadBindings {
                button("dash", GamepadButton.B)
            }
            animateLambda(durationSeconds = 0.5f) { p ->
                progressObserved = p
            }
            entity("Cam") {
                camera2D(viewportWidth = 320f, viewportHeight = 240f, zoom = 1.5f)
            }
            entity("Player") {
                position2D(100f, 120f)
                rigidBody2D(BodyType2D.DYNAMIC, gravityScale = 0.5f, fixedRotation = true) {
                    linearDamping = 0.2f
                }
                boxCollider2D(width = 24f, height = 40f)
                circleCollider2D(radius = 8f, isSensor = true)
                sprite2D(width = 32f, height = 32f, tintColor = RgbaColor(255, 255, 255, 255), zOrder = 2) {
                    flipX = true
                }
                svgCharacter2D(drawBoneOverlay = true)
                particles2D {
                    emitBurst(4)
                }
                tilemap2D(columns = 2, rows = 2) {
                    setTile(0, 1, 7)
                }
            }
        }

        expect(host.canvas.id).toEqual("g2d-canvas")
        expect(host.canvas.hasClass("game-2d")).toBe(true)

        host.scene.stepLogicTick(1f / 60f, FixedStepAccumulator(1f / 60f))
        host.stepVBlank(0.0)
        host.stepVBlank(250.0)

        val player = host.scene.findEntityByName("Player")
        expect(player).toBeNotNull()
        expect(player!!.getModule<SvgCharacter2DModule>()).toBeNotNull()
        expect(player.getModule<Sprite2DModule>()?.flipX).toBe(true)
        expect(player.getModule<Tilemap2DModule>()?.getTile(0, 1)).toEqual(7)
        expect(player.getModule<ParticleEmitter2DModule>()?.activeParticleCount).toEqual(4)
        expect(progressObserved > 0.4f).toBe(true)
        host.dispose()

        // Also cover GameSceneDslScope.physics2D directly
        val scene = stageScene("S2D") {
            physics2D(debugDraw = false)
        }
        expect(scene.subsystems.size).toEqual(1)
        scene.dispose()

        val world = world2D(gravity = Vec2(0f, -10f)) {
            dynamicBody(x = 0f, y = 4f) {
                circleFixture(radius = 0.5f, density = 1f)
            }
        }
        val debugContainer = Container()
        val debugCanvas = debugContainer.box2dDebugCanvas(
            world = world,
            width = 320,
            height = 240,
            pixelsPerMeter = 40f,
            id = "b2d-dbg",
            classes = "physics-debug"
        ) {
            staticBody(x = 0f, y = -2f) {
                boxFixture(2f, 0.5f)
            }
        }
        expect(debugCanvas.id).toEqual("b2d-dbg")
        expect(debugCanvas.hasClass("physics-debug")).toBe(true)
        debugCanvas.dispatchVBlankFrame(0.0)
        debugCanvas.dispatchVBlankFrame(16.67)
        expect(world.bodies.size).toEqual(2)
        expect(world.bodies[0].position.y < 4f).toBe(true)
        world.dispose()
    }
}

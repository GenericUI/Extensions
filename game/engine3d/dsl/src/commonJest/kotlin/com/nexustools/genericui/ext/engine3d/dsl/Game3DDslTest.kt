package com.nexustools.genericui.ext.engine3d.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.ext.box3d.BodyType3D
import com.nexustools.genericui.ext.box3d.Vec3
import com.nexustools.genericui.ext.box3d.dsl.world3D
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.engine.dsl.stageScene
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine3d.OrbitCamera3DModule
import com.nexustools.genericui.ext.engine3d.SkeletalModel3DModule
import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.genericui.ext.threejs.cameras.PerspectiveCamera
import com.nexustools.genericui.ext.threejs.core.Object3D
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val game3DDslSuite: JestSuiteNode = jestSuite("Game3DDslTest") {
    beforeEach {
        Canvas3DRegistry.overrideAllSupportForTesting()
    }

    afterEach {
        Canvas3DRegistry.resetForTesting()
    }

    it("game3DCanvasDslComposesPhysicsMeshesLightsCamerasAndHumanoidRig", timeoutMs = 15_000L) {
        val root = Container()
        var vblankAnimProgress = 0f
        val customCam = PerspectiveCamera(60f, 320f / 240f, 0.1f, 500f)

        val host = root.game3DCanvas(
            width = 320,
            height = 240,
            autoStart = false,
            id = "g3d-canvas",
            classes = "game-3d"
        ) {
            background(0x101828)
            activeCamera(customCam)
            physics3D(debugDraw = true)
            gamepadBindings {
                button("jump", GamepadButton.A)
            }
            animateLambda(durationSeconds = 1f) { p ->
                vblankAnimProgress = p
            }

            val hero = entity("Hero") {
                position(0f, 2f, 0f)
                rigidBody3D(BodyType3D.KINEMATIC, lockRotations = true)
                sphereCollider3D(radius = 0.5f)
                characterController3D()
                humanoidRig3D(colorHex = 0x38bdf8, scale = 1.2f) {
                    playClip("run", loop = true)
                }
            }

            entity("Crate") {
                position(2f, 4f, 0f)
                meshRenderer3D()
                rigidBody3D(BodyType3D.DYNAMIC)
                boxCollider3D()
            }

            entity("PropNode") {
                node3D(Object3D().apply { name = "Marker" })
            }

            entity("Sun") {
                directionalLight3D(colorHex = 0xffffff, intensity = 1.2f)
            }

            entity("Point") {
                pointLight3D(colorHex = 0xffcc88, intensity = 2f)
            }

            entity("FollowCam") {
                followCamera3D(target = hero)
            }

            entity("OrbCam") {
                orbitCamera3D(fov = 55f, aspect = 1.33f)
            }
        }

        expect(host.canvas.id).toEqual("g3d-canvas")
        expect(host.canvas.hasClass("game-3d")).toBe(true)
        expect(host.activeCamera).toBe(customCam)
        expect(host.threeScene.background).toBeNotNull()

        host.scene.stepLogicTick(1f / 60f, FixedStepAccumulator(1f / 60f))
        host.stepVBlank(0.0)
        host.stepVBlank(250.0)

        val hero = host.scene.findEntityByName("Hero")
        expect(hero).toBeNotNull()
        val rigMod = hero!!.getModule<SkeletalModel3DModule>()
        expect(rigMod).toBeNotNull()
        expect(rigMod!!.skeleton?.bones?.size).toEqual(15)
        expect(host.scene.findEntityByName("OrbCam")?.getModule<OrbitCamera3DModule>()).toBeNotNull()
        expect(vblankAnimProgress > 0.2f).toBe(true)
        host.dispose()

        val standalone = stageScene("S3D") {
            physics3D(debugDraw = false)
        }
        expect(standalone.subsystems.size).toEqual(1)
        standalone.dispose()

        val world = world3D(gravity = Vec3(0f, -9.81f, 0f)) {
            dynamicRigidBody(x = 0f, y = 4f, z = 0f) {
                sphereCollider(radius = 0.5f, density = 1f)
            }
        }
        val dbgRoot = Container()
        val dbgCanvas = dbgRoot.box3dDebugCanvas(
            world = world,
            width = 320,
            height = 240,
            id = "b3d-dbg",
            classes = "physics-3d"
        ) {
            staticRigidBody(x = 0f, y = -2f, z = 0f) {
                boxCollider(2f, 0.5f, 2f)
            }
        }
        expect(dbgCanvas.id).toEqual("b3d-dbg")
        expect(dbgCanvas.hasClass("physics-3d")).toBe(true)
        dbgCanvas.dispatchVBlankFrame(0.0)
        dbgCanvas.dispatchVBlankFrame(16.67)
        expect(world.bodies.size).toEqual(2)
        expect(world.bodies[0].position.y < 4f).toBe(true)
        world.dispose()
    }
}

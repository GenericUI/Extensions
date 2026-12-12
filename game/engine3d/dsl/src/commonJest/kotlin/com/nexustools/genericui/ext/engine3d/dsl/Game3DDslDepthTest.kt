package com.nexustools.genericui.ext.engine3d.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.gamepad.GamepadButton
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val game3DDslDepthSuite: JestSuiteNode = jestSuite("Game3DDslDepthTest") {

    beforeEach {
        Canvas3DRegistry.overrideAllSupportForTesting()
    }

    afterEach {
        Canvas3DRegistry.resetForTesting()
    }

    it("coversAllDefaultOverloadsAndConfigurationBlocksInGame3DDsl", timeoutMs = 15_000L) {
        val root = Container()
        val bareHost = root.game3DCanvas() // all defaults including id=null, classes=null, block=null
        expect(bareHost.canvas.id).toBeNull()
        bareHost.dispose()

        var animRan = false
        val fullHost = root.game3DCanvas(autoStart = true) {
            physics3D() // all defaults
            gamepadBindings {
                button("dash", GamepadButton.B)
            }
            animateLambda(durationSeconds = 0.4f) {
                animRan = true
            }
            entity() // default name/tag/block
            entity("Full3DEntity") {
                node3D {
                    object3D.name = "MutatedNode"
                }
                meshRenderer3D {
                    mesh.name = "MutatedMesh"
                }
                directionalLight3D {
                    light.intensity = 1.5f
                }
                pointLight3D {
                    light.intensity = 2.5f
                }
                orbitCamera3D {
                    controls.autoRotate = false
                }
                followCamera3D {
                    damping = 4f
                }
                rigidBody3D {
                    linearDamping = 0.3f
                }
                boxCollider3D(halfWidth = 1f, halfHeight = 1f, halfDepth = 1f)
                sphereCollider3D(radius = 0.75f)
                characterController3D {
                    maxStepHeight = 0.4f
                }
                humanoidRig3D() // all defaults, null block
            }
        }
        fullHost.stop()

        fullHost.scene.stepLogicTick(1f / 60f, FixedStepAccumulator(1f / 60f))
        fullHost.stepVBlank(0.0)
        fullHost.stepVBlank(200.0)
        expect(animRan).toBe(true)
        expect(fullHost.scene.rootEntities.size).toEqual(2)
        fullHost.dispose()

        val defaultDebugCanvas = root.box3dDebugCanvas()
        expect(defaultDebugCanvas.id).toBeNull()
        defaultDebugCanvas.dispatchVBlankFrame(16.0)
    }
}

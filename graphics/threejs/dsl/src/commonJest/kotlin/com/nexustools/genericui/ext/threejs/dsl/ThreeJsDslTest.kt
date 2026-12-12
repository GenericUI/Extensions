package com.nexustools.genericui.ext.threejs.dsl

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.threejs.geometries.BoxGeometry
import com.nexustools.genericui.ext.threejs.materials.MeshBasicMaterial
import com.nexustools.genericui.ext.threejs.math.Color
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val threeJsDslSuite: JestSuiteNode = jestSuite("ThreeJsDslTest") {
    beforeEach {

        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.OPENGL_ES,
            GpuBackendSupport(
                backend = GpuBackendType.OPENGL_ES,
                hardwareAvailable = true,
                softwareAvailable = true
            )
        )
        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.VULKAN,
            GpuBackendSupport(
                backend = GpuBackendType.VULKAN,
                hardwareAvailable = true,
                softwareAvailable = true
            )
        )

    }

    afterEach {

        Canvas3DRegistry.resetForTesting()

    }


    it("testThreeJsDsl") {

        val standaloneScene = scene {
            background(0x112233)
            perspectiveCamera(fov = 60f) {
                position.set(0f, 2f, 6f)
            }
            boxMesh(width = 2f, height = 2f, depth = 2f)
            ambientLight(intensity = 0.5f)
            directionalLight(intensity = 1.0f, x = 2f, y = 5f, z = 3f)
        }
        expect(standaloneScene.children.size).toEqual(4)

        val root = buildDiv {
            threeJsCanvas(
                width = 640,
                height = 480,
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                id = "three-gl"
            ) {
                sphereMesh(radius = 1.5f)
            }
            threeJsCanvas(
                width = 640,
                height = 480,
                backend = GpuBackendType.VULKAN,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                id = "three-vk"
            ) {
                boxMesh(width = 1f, height = 1f, depth = 1f)
            }
        }
        expect(root.children.size).toEqual(2)

    }

    it("testThreeSceneDslOrthographicGroupLightsAnimationAndSceneExtensions") {
        val orthoScene = scene {
            background(Color(0x224466))
            val cam = orthographicCamera(left = -4f, right = 4f, top = 4f, bottom = -4f) {
                position.set(0f, 0f, 10f)
            }
            expect(cam.type).toEqual("OrthographicCamera")
            val grp = group(name = "props") {
                position.set(1f, 2f, 3f)
            }
            expect(grp.name).toEqual("props")
            pointLight(colorHex = 0xffaa33, intensity = 1.5f, distance = 25f, decay = 2f) {
                position.set(2f, 4f, 1f)
            }
            mesh(BoxGeometry(2f, 2f, 2f), MeshBasicMaterial(Color(0xffffff)), name = "hero")
        }
        orthoScene.mesh(BoxGeometry(), MeshBasicMaterial(), name = "extMesh")
        orthoScene.perspectiveCamera(fov = 45f, aspect = 1.5f) {
            position.set(0f, 1f, 5f)
        }
        expect(orthoScene.getObjectByName("hero")).toBeNotNull()
        expect(orthoScene.getObjectByName("extMesh")).toBeNotNull()

        var animatedFrames = 0
        val root = buildDiv {
            threeJsCanvas(
                width = 160,
                height = 120,
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
                id = "anim-gl",
                classes = "viewport-3d"
            ) {
                val box = boxMesh(width = 1f, height = 1f, depth = 1f)
                onAnimate { _, _ ->
                    box.rotateY(0.1f)
                    animatedFrames++
                }
            }
        }
        val glCanvas = root.children[0] as Canvas3D
        expect(glCanvas.hasClass("viewport-3d")).toBe(true)
        glCanvas.dispatchVBlankFrame(16.0)
        expect(animatedFrames).toEqual(1)
    }
}

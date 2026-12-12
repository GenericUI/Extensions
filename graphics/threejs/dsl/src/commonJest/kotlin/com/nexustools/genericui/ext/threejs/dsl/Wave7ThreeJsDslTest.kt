package com.nexustools.genericui.ext.threejs.dsl

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave7ThreeJsDslSuite: JestSuiteNode = jestSuite("Wave7ThreeJsDslTest") {
    beforeEach {
        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.OPENGL_ES,
            GpuBackendSupport(
                backend = GpuBackendType.OPENGL_ES,
                hardwareAvailable = true,
                softwareAvailable = true
            )
        )
    }

    afterEach {
        Canvas3DRegistry.resetForTesting()
    }

    it("covers all default arguments and optional block branches in ThreeSceneDslScope and DslThreeJsBuilders") {
        val emptyScene = scene()
        expect(emptyScene.children.size).toEqual(0)

        val defaultMesh = emptyScene.mesh()
        val configuredMesh = emptyScene.mesh {
            name = "configured"
            position.set(1f, 2f, 3f)
        }
        val defaultCam = emptyScene.perspectiveCamera()
        expect(defaultMesh.name).toEqual("")
        expect(configuredMesh.name).toEqual("configured")
        expect(defaultCam.fov).toEqual(50f)
        expect(emptyScene.children.size).toEqual(3)

        val scoped = ThreeSceneDslScope()
        val pCam = scoped.perspectiveCamera()
        val oCam = scoped.orthographicCamera()
        val mDefault = scoped.mesh()
        val mNamedBlock = scoped.mesh(name = "named") {
            position.set(2f, 0f, 0f)
        }
        val boxDefault = scoped.boxMesh()
        val sphereDefault = scoped.sphereMesh()
        val grpDefault = scoped.group()
        val ambDefault = scoped.ambientLight()
        val ambBlock = scoped.ambientLight {
            intensity = 0.25f
        }
        val dirDefault = scoped.directionalLight()
        val dirBlock = scoped.directionalLight {
            intensity = 0.75f
        }
        val ptDefault = scoped.pointLight()

        expect(pCam.fov).toEqual(50f)
        expect(oCam.left).toEqual(-1f)
        expect(scoped.activeCamera === oCam).toBe(true)
        expect(mDefault.name).toEqual("")
        expect(mNamedBlock.name).toEqual("named")
        expect(boxDefault.type).toEqual("Mesh")
        expect(sphereDefault.type).toEqual("Mesh")
        expect(grpDefault.name).toEqual("")
        expect(ambDefault.intensity).toEqual(1f)
        expect(ambBlock.intensity).toEqual(0.25f)
        expect(dirDefault.intensity).toEqual(1f)
        expect(dirBlock.intensity).toEqual(0.75f)
        expect(ptDefault.decay).toEqual(2f)
        expect(scoped.renderer).toBeNull()

        val root = buildDiv {
            val defaultCanvas = threeJsCanvas()
            expect(defaultCanvas.initialWidth).toEqual(800)
            expect(defaultCanvas.initialHeight).toEqual(600)
            expect(defaultCanvas.id).toBeNull()
        }
        val canvas = root.children[0] as Canvas3D
        canvas.dispatchVBlankFrame(16.0)
        expect(root.children.size).toEqual(1)
    }
}

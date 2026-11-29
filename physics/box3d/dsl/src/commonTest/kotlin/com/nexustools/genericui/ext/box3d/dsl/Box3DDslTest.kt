package com.nexustools.genericui.ext.box3d.dsl

import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val box3DDslSuite: JestSuiteNode = jestSuite("Box3DDslTest") {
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


    it("testBox3DDsl") {

        val w = world3D {
            staticRigidBody(x = 0f, y = -2f, z = 0f) {
                boxCollider(hx = 10f, hy = 0.5f, hz = 10f, density = 0f)
            }
            dynamicRigidBody(x = 0f, y = 5f, z = 0f) {
                sphereCollider(radius = 0.5f, density = 1f)
            }
        }
        expect(w.bodies.size).toEqual(2)

        val root = buildDiv {
            box3dDebugCanvas(world = w, width = 800, height = 600, id = "b3d-canvas")
        }
        expect(root.children.size).toEqual(1)

    }
}

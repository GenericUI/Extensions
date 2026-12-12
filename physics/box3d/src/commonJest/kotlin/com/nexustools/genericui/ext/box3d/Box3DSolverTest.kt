package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val box3DSolverSuite: JestSuiteNode = jestSuite("Box3DSolverTest") {

    afterEach {
        GenericUiExtensionRegistry.clear()
    }

    it("Box3DRuntimeConfig defaults enableVulkan to true and honors GenericUiExtensionRegistry", timeoutMs = 15_000L) {
        GenericUiExtensionRegistry.clear()
        expect(Box3DRuntimeConfig.defaultEnableVulkan()).toBe(true)
        expect(Box3DRuntimeConfig.defaultPreferGpuProcess()).toBe(false)

        GenericUiExtensionRegistry.setExtensionProperty(Box3DRuntimeConfig.PROPERTY_ENABLE_VULKAN, false)
        GenericUiExtensionRegistry.setExtensionProperty(Box3DRuntimeConfig.PROPERTY_PREFER_GPU_PROCESS, true)
        expect(Box3DRuntimeConfig.defaultEnableVulkan()).toBe(false)
        expect(Box3DRuntimeConfig.defaultPreferGpuProcess()).toBe(true)
    }

    it("disabled Vulkan and forced software report GpuExecutionMode.SOFTWARE", timeoutMs = 15_000L) {
        val disabledWorld = World3D(
            gravity = Vec3(0f, -9.81f, 0f),
            config = World3DConfig(enableVulkan = false)
        )
        expect(disabledWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
        disabledWorld.dispose()

        val softwareWorld = World3D(
            gravity = Vec3(0f, -9.81f, 0f),
            config = World3DConfig(enableVulkan = true, forceSoftware = true)
        )
        expect(softwareWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
        softwareWorld.dispose()
    }

    it("CpuBox3DBackend solves OBB-OBB SAT GJK convex hulls axis locks angular impulses and transform callback sync", timeoutMs = 15_000L) {
        val world = World3D(
            gravity = Vec3(0f, -10f, 0f),
            config = World3DConfig(enableVulkan = false)
        )

        val ground = world.createRigidBody(RigidBodyDesc3D.fixed(0f, -0.5f, 0f))
        ground.attachCollider(ColliderDesc3D(BoxShape3D(20f, 0.5f, 20f)))

        // Off-center box hitting edge of static block generates 3D angular velocity
        val stepBlock = world.createRigidBody(RigidBodyDesc3D.fixed(-0.6f, 0.5f, 0f))
        stepBlock.attachCollider(ColliderDesc3D(BoxShape3D(0.5f, 0.5f, 0.5f)))

        val syncedPos = Vec3()
        val syncedRot = Quat3D()
        val fallingBox = world.createRigidBody(RigidBodyDesc3D.dynamic(0.1f, 1.8f, 0f)) { updated ->
            syncedPos.copy(updated.position)
            syncedRot.copy(updated.rotation)
        }
        fallingBox.attachCollider(ColliderDesc3D(BoxShape3D(0.5f, 0.5f, 0.5f), density = 1f, friction = 0.4f))

        // ConvexHull via GJK/EPA
        val hullVerts = listOf(
            Vec3(-0.4f, -0.4f, -0.4f),
            Vec3(0.4f, -0.4f, -0.4f),
            Vec3(0.4f, -0.4f, 0.4f),
            Vec3(-0.4f, -0.4f, 0.4f),
            Vec3(0f, 0.5f, 0f)
        )
        val hullBody = world.createRigidBody(RigidBodyDesc3D.dynamic(4f, 1.2f, 0f))
        hullBody.attachCollider(ColliderDesc3D(ConvexHullShape3D(hullVerts), density = 1f))

        // Locked Y translation body must remain at initial Y
        val lockedBody = world.createRigidBody(
            RigidBodyDesc3D.dynamic(-5f, 3f, 0f).apply { lockTranslationsY = true }
        )
        lockedBody.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), density = 1f))

        repeat(45) {
            world.step(1f / 60f)
        }

        // Falling box rotated around Z due to off-center contact
        expect(abs(fallingBox.transform.rotation.z) > 0.01f).toBe(true)
        // Transform callback synced cleanly
        expect(abs(syncedPos.y - fallingBox.position.y) < 1e-5f).toBe(true)
        expect(abs(syncedRot.z - fallingBox.rotation.z) < 1e-5f).toBe(true)
        // ConvexHull rested near ground
        expect(hullBody.position.y > 0.1f && hullBody.position.y < 0.7f).toBe(true)
        // Locked Y body stayed at y = 3.0
        expect(abs(lockedBody.position.y - 3f) < 1e-5f).toBe(true)

        world.dispose()
    }
}

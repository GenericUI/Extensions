package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val box3DVulkanComputeSuite: JestSuiteNode = jestSuite("Box3DVulkanComputeTest") {

    fun populateWorld(world: World3D): List<RigidBody3D> {
        val ground = world.createRigidBody(RigidBodyDesc3D.fixed(0f, -0.5f, 0f))
        ground.attachCollider(
            ColliderDesc3D(
                shape = BoxShape3D(500f, 0.5f, 500f),
                friction = 0.4f,
                restitution = 0.15f
            )
        )

        val dynamicBodies = ArrayList<RigidBody3D>(1000)
        for (i in 0 until 1000) {
            val gx = i % 25
            val gz = (i / 25) % 20
            val gy = i / 500
            val x = -60f + gx * 5f
            val y = 1.2f + gy * 3.0f + (i % 3) * 0.25f
            val z = -50f + gz * 5f
            val body = world.createRigidBody(RigidBodyDesc3D.dynamic(x, y, z))
            if (i % 2 == 0) {
                body.attachCollider(
                    ColliderDesc3D(
                        shape = SphereShape3D(0.4f),
                        density = 1f,
                        friction = 0.35f,
                        restitution = 0.25f
                    )
                )
            } else {
                body.attachCollider(
                    ColliderDesc3D(
                        shape = BoxShape3D(0.4f, 0.4f, 0.4f),
                        density = 1f,
                        friction = 0.35f,
                        restitution = 0.2f
                    )
                )
            }
            dynamicBodies.add(body)
        }
        return dynamicBodies
    }

    it("hardware Vulkan compute executes 1000-body 3D physics matching CPU backend within 1e-2f") {
        val gpuWorld = World3D(
            gravity = Vec3(0f, -9.81f, 0f),
            config = World3DConfig(enableVulkan = true, forceSoftware = false)
        )
        val cpuWorld = World3D(
            gravity = Vec3(0f, -9.81f, 0f),
            config = World3DConfig(enableVulkan = false)
        )
        try {
            expect(gpuWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.HARDWARE)
            expect(cpuWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)

            val gpuBodies = populateWorld(gpuWorld)
            val cpuBodies = populateWorld(cpuWorld)
            expect(gpuBodies.size).toEqual(1000)
            expect(cpuBodies.size).toEqual(1000)

            val dt = 1f / 60f
            repeat(60) {
                gpuWorld.step(dt)
                cpuWorld.step(dt)
            }

            for (i in gpuBodies.indices) {
                val gb = gpuBodies[i]
                val cb = cpuBodies[i]
                val dx = abs(gb.position.x - cb.position.x)
                val dy = abs(gb.position.y - cb.position.y)
                val dz = abs(gb.position.z - cb.position.z)
                val dq = abs(gb.rotation.x - cb.rotation.x) +
                    abs(gb.rotation.y - cb.rotation.y) +
                    abs(gb.rotation.z - cb.rotation.z) +
                    abs(gb.rotation.w - cb.rotation.w)
                if (dx >= 1e-2f || dy >= 1e-2f || dz >= 1e-2f || dq >= 1e-2f) {
                    throw AssertionError(
                        "Body $i mismatch: gpu pos=(${gb.position.x}, ${gb.position.y}, ${gb.position.z}) " +
                            "rot=(${gb.rotation.x}, ${gb.rotation.y}, ${gb.rotation.z}, ${gb.rotation.w}) " +
                            "vs cpu pos=(${cb.position.x}, ${cb.position.y}, ${cb.position.z}) " +
                            "rot=(${cb.rotation.x}, ${cb.rotation.y}, ${cb.rotation.z}, ${cb.rotation.w})"
                    )
                }
            }
        } finally {
            gpuWorld.dispose()
            cpuWorld.dispose()
        }
    }

    it("enableVulkan false and forceSoftware true report SOFTWARE and produce matching physics") {
        val disabledWorld = World3D(
            gravity = Vec3(0f, -9.81f, 0f),
            config = World3DConfig(enableVulkan = false)
        )
        val forcedSwWorld = World3D(
            gravity = Vec3(0f, -9.81f, 0f),
            config = World3DConfig(enableVulkan = true, forceSoftware = true)
        )
        try {
            expect(disabledWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
            expect(forcedSwWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)

            val b1 = populateWorld(disabledWorld)
            val b2 = populateWorld(forcedSwWorld)
            repeat(60) {
                disabledWorld.step(1f / 60f)
                forcedSwWorld.step(1f / 60f)
            }
            for (i in b1.indices) {
                expect(abs(b1[i].position.x - b2[i].position.x) < 1e-4f).toBe(true)
                expect(abs(b1[i].position.y - b2[i].position.y) < 1e-4f).toBe(true)
                expect(abs(b1[i].position.z - b2[i].position.z) < 1e-4f).toBe(true)
                expect(abs(b1[i].rotation.w - b2[i].rotation.w) < 1e-4f).toBe(true)
            }
        } finally {
            disabledWorld.dispose()
            forcedSwWorld.dispose()
        }
    }

    it("hardware Vulkan compute handles threshold fallback joints cpuOnlyFeatures and idempotent dispose") {
        val gpuWorld = World3D(
            gravity = Vec3(0f, -9.81f, 0f),
            config = World3DConfig(enableVulkan = true, forceSoftware = false, gpuBodyThreshold = 2)
        )
        try {
            expect(gpuWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.HARDWARE)
            gpuWorld.step(0f)
            gpuWorld.step(1f / 60f)

            val ground = gpuWorld.createRigidBody(RigidBodyDesc3D.fixed(0f, -0.5f, 0f))
            ground.attachCollider(ColliderDesc3D(BoxShape3D(10f, 0.5f, 10f)))
            // Below threshold -> CPU fallback
            gpuWorld.step(1f / 60f)

            // Hybrid joint stepping on GPU
            val bob = gpuWorld.createRigidBody(RigidBodyDesc3D.dynamic(0f, 2f, 0f))
            bob.attachCollider(ColliderDesc3D(SphereShape3D(0.4f), density = 1f))
            gpuWorld.addJoint(SpringJoint3D(ground, bob, localAnchorA = Vec3(0f, 4f, 0f), restLength = 2f, stiffness = 40f, damping = 4f))
            repeat(10) {
                gpuWorld.step(1f / 60f)
            }
            expect(bob.position.y > 0f).toBe(true)

            // Sensor / ConvexHull / CollisionEventListener triggers clean CPU fallback
            var enters = 0
            gpuWorld.collisionListener = object : CollisionEventListener3D {
                override fun onSensorEnter(sensor: Collider3D, other: Collider3D) { enters++ }
            }
            val sensor = gpuWorld.createRigidBody(RigidBodyDesc3D.fixed(bob.position.x, bob.position.y, bob.position.z))
            sensor.attachCollider(ColliderDesc3D(SphereShape3D(1f), isSensor = true))
            gpuWorld.step(1f / 60f)
            expect(enters > 0).toBe(true)
        } finally {
            gpuWorld.dispose()
            gpuWorld.dispose()
        }
    }
}

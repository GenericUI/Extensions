package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI

private class W13DebugDraw3D : PhysicsDebugDraw3D {
    override var showColliders: Boolean = true
    override var showAABBs: Boolean = true
    override var showJoints: Boolean = true
    override var showContacts: Boolean = true
    var shapesDrawn = 0
    var linesDrawn = 0

    override fun drawColliderShape(collider: Collider3D, worldTransform: Transform3D, color: RgbaColor) {
        shapesDrawn++
    }

    override fun drawLine(start: Vec3, end: Vec3, color: RgbaColor) {
        linesDrawn++
    }
}

@JestSuite
val wave13Box3dCoverageSuite: JestSuiteNode = jestSuite("Wave13Box3dCoverageTest") {

    it("covers VulkanComputeBox3DBackend uploadSceneBuffers with KINEMATIC, CapsuleShape3D, CylinderShape3D, axis locks, sleeping, and double dispose", timeoutMs = 15_000L) {
        // Pure GPU-supported shapes only (no CONVEX_HULL/TRI_MESH/HEIGHTFIELD/sensors/joints/listener)
        val world = World3D(
            gravity = Vec3(0f, -9.8f, 0f),
            config = World3DConfig(enableVulkan = true, forceSoftware = false, gpuBodyThreshold = 1)
        )
        try {
            val ground = world.createRigidBody(RigidBodyDesc3D.fixed(0f, -0.5f, 0f))
            ground.attachCollider(ColliderDesc3D(BoxShape3D(20f, 0.5f, 20f)))

            val kinCap = world.createRigidBody(RigidBodyDesc3D.kinematic(0f, 1.0f, 0f))
            kinCap.attachCollider(ColliderDesc3D(CapsuleShape3D(0.4f, 0.35f), density = 1f))

            val dynCyl = world.createRigidBody(RigidBodyDesc3D.dynamic(0f, 2.0f, 0f)).apply {
                lockTranslationsX = true
                lockTranslationsY = true
                lockTranslationsZ = true
                lockRotationsX = true
                lockRotationsY = true
                lockRotationsZ = true
                isAwake = false
            }
            dynCyl.attachCollider(ColliderDesc3D(CylinderShape3D(0.5f, 0.4f), density = 1f))

            val dynSph = world.createRigidBody(RigidBodyDesc3D.dynamic(1.5f, 1.5f, 0f))
            dynSph.attachCollider(ColliderDesc3D(SphereShape3D(0.4f), density = 1f))

            world.step(1f / 60f)
            expect(world.bodies.size).toEqual(4)
            expect(
                world.activeSolverExecutionMode == GpuExecutionMode.HARDWARE ||
                    world.activeSolverExecutionMode == GpuExecutionMode.SOFTWARE
            ).toBe(true)

            // Double dispose idempotency
            world.dispose()
        } finally {
            world.dispose()
        }
    }

    it("covers CpuBox3DBackend Sphere-vs-Box flip=false, GJK 3/4-simplex pruning, Box-Box fallback, and PhysicsDebugDraw3D flags/sleeping", timeoutMs = 15_000L) {
        val world = World3D(gravity = Vec3(0f, 0f, 0f), config = World3DConfig(enableVulkan = false))
        try {
            // 1. Sphere (created first, NO joint blocking collision) vs Box -> flip = false (lines 217, 356)
            val sphFirst = world.createRigidBody(RigidBodyDesc3D.dynamic(0f, 0f, 0.9f))
            sphFirst.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), density = 1f))
            val boxSecond = world.createRigidBody(RigidBodyDesc3D.fixed(0f, 0f, 0f))
            boxSecond.attachCollider(ColliderDesc3D(BoxShape3D(1f, 1f, 1f)))

            // 2. Sleeping body for PhysicsDebugDraw3D sleepingBodyColor branch
            val sleeper = world.createRigidBody(RigidBodyDesc3D.dynamic(50f, 0f, 0f)).apply {
                isAwake = false
            }
            sleeper.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), density = 1f))

            // 3. Multiple skewed ConvexHull / Cylinder overlaps across octants to hit GJK 3-simplex & 4-simplex branches
            val hullPts = listOf(
                Vec3(-1f, -0.6f, -0.8f), Vec3(1f, -0.6f, -0.8f), Vec3(0.8f, 1.0f, -0.4f), Vec3(-0.7f, 0.9f, -0.6f),
                Vec3(-0.8f, -0.5f, 0.9f), Vec3(0.9f, -0.7f, 0.8f), Vec3(0.4f, 0.8f, 1.1f), Vec3(-0.9f, 0.6f, 0.7f)
            )
            val qA = Quat3D().setFromAxisAngle(Vec3(1f, 2f, -1f).normalized(), (PI / 3.0).toFloat())
            val qB = Quat3D().setFromAxisAngle(Vec3(-2f, 1f, 3f).normalized(), (PI / 4.0).toFloat())
            val offsets = listOf(
                Vec3(0.9f, 0.5f, 0.4f),
                Vec3(-0.9f, 0.6f, -0.3f),
                Vec3(0.4f, -0.8f, 0.7f),
                Vec3(-0.5f, -0.7f, -0.8f),
                Vec3(0.1f, 0.2f, 1.1f),
                Vec3(1.1f, -0.2f, 0.1f)
            )
            for ((idx, off) in offsets.withIndex()) {
                val baseX = 100f + idx * 15f
                val b1 = world.createRigidBody(RigidBodyDesc3D(BodyType3D.STATIC, Vec3(baseX, 0f, 0f), qA))
                b1.attachCollider(ColliderDesc3D(ConvexHullShape3D(hullPts)))
                val b2 = world.createRigidBody(RigidBodyDesc3D(BodyType3D.DYNAMIC, Vec3(baseX, 0f, 0f) + off, qB))
                b2.attachCollider(ColliderDesc3D(CylinderShape3D(0.7f, 0.8f), density = 1f))
            }

            // 4. Deeply rotated Box-Box overlap
            val rotBoxA = world.createRigidBody(RigidBodyDesc3D(BodyType3D.STATIC, Vec3(250f, 0f, 0f), qA))
            rotBoxA.attachCollider(ColliderDesc3D(BoxShape3D(1f, 1f, 1f)))
            val rotBoxB = world.createRigidBody(RigidBodyDesc3D(BodyType3D.DYNAMIC, Vec3(250.35f, 0.25f, -0.2f), qB))
            rotBoxB.attachCollider(ColliderDesc3D(BoxShape3D(0.9f, 0.9f, 0.9f), density = 1f))

            world.step(1f / 60f)
            expect(world.contactManifolds.isNotEmpty()).toBe(true)

            val dbg = W13DebugDraw3D()
            var customStepped = 0f
            val customCb = dbg.createFrameStepCallback(world, maxDeltaSeconds = 0.02f) { dt ->
                customStepped = dt
            }
            customCb(0f)
            expect(customStepped).toEqual(0f)

            dbg.showColliders = false
            dbg.showAABBs = false
            dbg.showJoints = false
            dbg.showContacts = false
            dbg.renderWorld(world)
            expect(dbg.shapesDrawn > 0).toBe(true)
        } finally {
            world.dispose()
        }
    }
}

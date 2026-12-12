package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI

private class W12DebugDraw3D : PhysicsDebugDraw3D {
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
val wave12Box3DCoverageSuite: JestSuiteNode = jestSuite("Wave12Box3DCoverageTest") {

    it("covers CpuBox3DBackend Sphere-vs-Box order, GJK-EPA simplex inflation and zero-dir hit, World3D Z-face raycast, Joint3D userData, and PhysicsDebugDraw3D defaults", timeoutMs = 15_000L) {
        val world = World3D(gravity = Vec3(0f, 0f, 0f), config = World3DConfig(enableVulkan = false))
        try {
            // 1. Sphere (created FIRST = A) vs Box (created SECOND = B) -> collideSphereBox(flip = false)
            val sphFirst = world.createRigidBody(RigidBodyDesc3D.dynamic(0f, 0f, 0.8f))
            sphFirst.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), density = 1f))
            val boxSecond = world.createRigidBody(RigidBodyDesc3D.fixed(0f, 0f, 0f))
            boxSecond.attachCollider(ColliderDesc3D(BoxShape3D(1f, 1f, 1f)))

            // 2. Touching ConvexHullShape3D pair at exact boundary -> dir.lengthSq() < 1e-12f on iter 0 & simplex inflation
            val hullPts = listOf(
                Vec3(-1f, -1f, -1f), Vec3(1f, -1f, -1f), Vec3(1f, 1f, -1f), Vec3(-1f, 1f, -1f),
                Vec3(-1f, -1f, 1f), Vec3(1f, -1f, 1f), Vec3(1f, 1f, 1f), Vec3(-1f, 1f, 1f)
            )
            val hullTouchA = world.createRigidBody(RigidBodyDesc3D.fixed(20f, 0f, 0f))
            hullTouchA.attachCollider(ColliderDesc3D(ConvexHullShape3D(hullPts)))
            val hullTouchB = world.createRigidBody(RigidBodyDesc3D.dynamic(22f, 0f, 0f))
            hullTouchB.attachCollider(ColliderDesc3D(ConvexHullShape3D(hullPts), density = 1f))

            // 3. Off-axis Cylinder vs ConvexHull & rotated Cylinder vs Cylinder to exercise GJK 3/4-simplex pruning & EPA
            val qTilt = Quat3D().setFromAxisAngle(Vec3(1f, 1f, 0f).normalized(), (PI / 5.0).toFloat())
            val cylA = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.STATIC, position = Vec3(40f, 0f, 0f), rotation = qTilt))
            cylA.attachCollider(ColliderDesc3D(CylinderShape3D(0.8f, 0.6f)))
            val hullB = world.createRigidBody(RigidBodyDesc3D.dynamic(40.55f, 0.45f, 0.35f))
            hullB.attachCollider(ColliderDesc3D(ConvexHullShape3D(hullPts.map { it * 0.6f }), density = 1f))

            val cylC = world.createRigidBody(RigidBodyDesc3D.fixed(60f, 0f, 0f))
            cylC.attachCollider(ColliderDesc3D(CylinderShape3D(0.7f, 0.7f)))
            val cylD = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.DYNAMIC, position = Vec3(60.4f, 0.6f, 0.5f), rotation = qTilt))
            cylD.attachCollider(ColliderDesc3D(CylinderShape3D(0.7f, 0.7f), density = 1f))

            // 4. Joint3D userData
            val j = FixedJoint3D(sphFirst, boxSecond)
            j.userData = "w12-joint"
            expect(j.userData).toEqual("w12-joint")
            world.addJoint(j)

            world.step(1f / 60f)
            expect(world.contactManifolds.isNotEmpty()).toBe(true)

            // 5. World3D Z-face raycast hit (line 139)
            val zHit = world.raycastClosest(Ray3D(Vec3(0f, 0f, -5f), Vec3(0f, 0f, 1f)))
            expect(zHit).toBeNotNull()

            // 6. PhysicsDebugDraw3D default createFrameStepCallback(world)
            val dbg = W12DebugDraw3D()
            val defaultStepCb = dbg.createFrameStepCallback(world)
            defaultStepCb(0.016f)
            expect(dbg.shapesDrawn > 0).toBe(true)
            expect(dbg.linesDrawn > 0).toBe(true)
        } finally {
            world.dispose()
        }
    }

    it("covers VulkanComputeBox3DBackend packing for KINEMATIC, CapsuleShape3D, CylinderShape3D, and ConvexHullShape3D", timeoutMs = 15_000L) {
        val world = World3D(
            gravity = Vec3(0f, -9.8f, 0f),
            config = World3DConfig(enableVulkan = true, forceSoftware = false, gpuBodyThreshold = 1)
        )
        try {
            val kinCap = world.createRigidBody(RigidBodyDesc3D.kinematic(0f, 1f, 0f))
            kinCap.attachCollider(ColliderDesc3D(CapsuleShape3D(0.4f, 0.25f), density = 1f))

            val dynCyl = world.createRigidBody(RigidBodyDesc3D.dynamic(0f, 2f, 0f))
            dynCyl.attachCollider(ColliderDesc3D(CylinderShape3D(0.5f, 0.3f), density = 1f))

            val statHull = world.createRigidBody(RigidBodyDesc3D.fixed(0f, 0f, 0f))
            statHull.attachCollider(
                ColliderDesc3D(
                    ConvexHullShape3D(
                        listOf(Vec3(-1f, -0.5f, -1f), Vec3(1f, -0.5f, -1f), Vec3(0f, 0.5f, 1f), Vec3(0f, -0.5f, 1f))
                    )
                )
            )

            world.step(1f / 60f)
            expect(world.bodies.size).toEqual(3)
        } finally {
            world.dispose()
        }
    }
}

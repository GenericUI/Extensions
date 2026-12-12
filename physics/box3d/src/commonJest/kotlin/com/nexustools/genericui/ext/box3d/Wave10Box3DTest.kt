package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI

private class W10CollisionListener3D : CollisionEventListener3D

private class W10DebugDraw3D : PhysicsDebugDraw3D {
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
val wave10Box3DSuite: JestSuiteNode = jestSuite("Wave10Box3DTest") {

    it("covers CpuBox3DBackend remaining narrowphase pairs, inside-box faces, edge-edge, GJK-EPA, joints, DebugDraw, and Vulkan disabled", timeoutMs = 15_000L) {
        val world = World3D(gravity = Vec3(0f, 0f, 0f), config = World3DConfig(enableVulkan = false))

        // 1. Sphere (A) vs Box (B) with sphere center INSIDE box closest to X, Y, Z faces (flip = false)
        val boxTarget = world.createRigidBody(RigidBodyDesc3D.fixed(0f, 0f, 0f))
        boxTarget.attachCollider(ColliderDesc3D(BoxShape3D(2f, 2f, 2f)))

        val sphInsideX = world.createRigidBody(RigidBodyDesc3D.dynamic(1.8f, 0f, 0f))
        sphInsideX.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), density = 1f))
        val sphInsideY = world.createRigidBody(RigidBodyDesc3D.dynamic(0f, 1.8f, 0f))
        sphInsideY.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), density = 1f))
        val sphInsideZ = world.createRigidBody(RigidBodyDesc3D.dynamic(0f, 0f, 1.8f))
        sphInsideZ.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), density = 1f))

        // 2. Sphere (A) vs Capsule (B) -> flip = true (lines 229, 385)
        val sphFirst = world.createRigidBody(RigidBodyDesc3D.dynamic(20f, 0.2f, 0f))
        sphFirst.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), density = 1f))
        val capSecond = world.createRigidBody(RigidBodyDesc3D.fixed(20f, 0f, 0f))
        capSecond.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.4f)))

        // 3. Box vs Box Edge-Edge contact (rotated 45 deg around orthogonal axes so cross edge axis has smallest penetration)
        val qZ45 = Quat3D().setFromAxisAngle(Vec3.UNIT_Z, (PI / 4.0).toFloat())
        val qX45 = Quat3D().setFromAxisAngle(Vec3.UNIT_X, (PI / 4.0).toFloat())
        val edgeBoxA = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.STATIC, position = Vec3(40f, 0f, 0f), rotation = qZ45))
        edgeBoxA.attachCollider(ColliderDesc3D(BoxShape3D(0.5f, 0.5f, 2.0f)))
        val edgeBoxB = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.DYNAMIC, position = Vec3(40f, 1.15f, 0f), rotation = qX45))
        edgeBoxB.attachCollider(ColliderDesc3D(BoxShape3D(2.0f, 0.5f, 0.5f), density = 1f))

        // 4. Dynamic Box (A) vs Heightfield (B) -> hfIsA = false (line 631)
        val boxOverHf = world.createRigidBody(RigidBodyDesc3D.dynamic(60f, 0.3f, 0f))
        boxOverHf.attachCollider(ColliderDesc3D(BoxShape3D(0.4f, 0.4f, 0.4f), density = 1f))
        val hfSecond = world.createRigidBody(RigidBodyDesc3D.fixed(60f, 0f, 0f))
        hfSecond.attachCollider(ColliderDesc3D(HeightfieldShape3D(3, 3, FloatArray(9) { 0.5f }, Vec3(2f, 1f, 2f))))

        // 5. Dynamic Sphere (A) vs TriMesh (B) -> meshIsA = false (line 681)
        val sphOverMesh = world.createRigidBody(RigidBodyDesc3D.dynamic(80.5f, 0.2f, 0.5f))
        sphOverMesh.attachCollider(ColliderDesc3D(SphereShape3D(0.4f), density = 1f))
        val meshSecond = world.createRigidBody(RigidBodyDesc3D.fixed(80f, 0f, 0f))
        meshSecond.attachCollider(
            ColliderDesc3D(
                TriMeshShape3D(
                    listOf(Vec3(0f, 0f, 0f), Vec3(2f, 0f, 0f), Vec3(0f, 0f, 2f)),
                    intArrayOf(0, 1, 2)
                )
            )
        )

        // 6. GJK + EPA convex pairs at overlapping/skewed poses (Cylinder, ConvexHull, Capsule-Box)
        val cylA = world.createRigidBody(RigidBodyDesc3D.dynamic(100f, 0f, 0f))
        cylA.attachCollider(ColliderDesc3D(CylinderShape3D(0.6f, 0.5f), density = 1f))
        val cylB = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.STATIC, position = Vec3(100f, 0f, 0f), rotation = qZ45))
        cylB.attachCollider(ColliderDesc3D(CylinderShape3D(0.6f, 0.5f)))

        val hullPts = listOf(
            Vec3(-0.5f, -0.5f, -0.5f), Vec3(0.5f, -0.5f, -0.5f),
            Vec3(0f, -0.5f, 0.6f), Vec3(0f, 0.7f, 0f)
        )
        val hullA = world.createRigidBody(RigidBodyDesc3D.dynamic(120f, 0.1f, 0.1f))
        hullA.attachCollider(ColliderDesc3D(ConvexHullShape3D(hullPts), density = 1f))
        val hullB = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.STATIC, position = Vec3(120.2f, 0f, 0f), rotation = qX45))
        hullB.attachCollider(ColliderDesc3D(ConvexHullShape3D(hullPts)))

        val capGjk = world.createRigidBody(RigidBodyDesc3D.dynamic(140f, 0.3f, 0f))
        capGjk.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.3f), density = 1f))
        val boxGjk = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.STATIC, position = Vec3(140.1f, 0f, 0f), rotation = qZ45))
        boxGjk.attachCollider(ColliderDesc3D(BoxShape3D(0.5f, 0.5f, 0.5f)))

        // 7. Zero-length capsules & skewed t > 1 capsule pair (closestPointsBetweenSegments lines 876-896)
        val zeroCapA = world.createRigidBody(RigidBodyDesc3D.dynamic(160f, 0f, 0f))
        zeroCapA.attachCollider(ColliderDesc3D(CapsuleShape3D(0f, 0.5f), density = 1f))
        val zeroCapB = world.createRigidBody(RigidBodyDesc3D.fixed(160.2f, 0f, 0f))
        zeroCapB.attachCollider(ColliderDesc3D(CapsuleShape3D(0f, 0.5f)))

        val zeroCapC = world.createRigidBody(RigidBodyDesc3D.dynamic(180f, 0f, 0f))
        zeroCapC.attachCollider(ColliderDesc3D(CapsuleShape3D(0f, 0.5f), density = 1f))
        val normalCapD = world.createRigidBody(RigidBodyDesc3D.fixed(180.2f, 0f, 0f))
        normalCapD.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.5f)))

        val normalCapE = world.createRigidBody(RigidBodyDesc3D.dynamic(200f, 0f, 0f))
        normalCapE.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.5f), density = 1f))
        val zeroCapF = world.createRigidBody(RigidBodyDesc3D.fixed(200.2f, 0f, 0f))
        zeroCapF.attachCollider(ColliderDesc3D(CapsuleShape3D(0f, 0.5f)))

        val skewCapA = world.createRigidBody(RigidBodyDesc3D.dynamic(220f, 1.2f, 0f))
        skewCapA.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.4f), density = 1f))
        val skewCapB = world.createRigidBody(
            RigidBodyDesc3D(type = BodyType3D.STATIC, position = Vec3(220.2f, 0f, 0f), rotation = qZ45)
        )
        skewCapB.attachCollider(ColliderDesc3D(CapsuleShape3D(0.3f, 0.4f)))

        world.step(1f / 60f)
        expect(world.contactManifolds.isNotEmpty()).toBe(true)

        // 8. CollisionEventListener3D default methods & Raycast X-face hit (World3D line 137)
        val listener: CollisionEventListener3D = W10CollisionListener3D()
        val m0 = world.contactManifolds.first()
        listener.onCollisionEnter(m0)
        listener.onCollisionStay(m0)
        listener.onCollisionExit(m0.colliderA, m0.colliderB)
        listener.onSensorEnter(m0.colliderA, m0.colliderB)
        listener.onSensorExit(m0.colliderA, m0.colliderB)

        val xHit = world.raycastClosest(Ray3D(Vec3(-5f, 0f, 0f), Vec3(1f, 0f, 0f)))
        expect(xHit).toBeNotNull()

        // 9. RigidBodyDesc3D 0-arg factories, Transform3D.copy, RigidBody3D.rotation setter, TriMesh empty AABB, Joint defaults
        val dynDesc = RigidBodyDesc3D.dynamic()
        val fixDesc = RigidBodyDesc3D.fixed()
        val kinDesc = RigidBodyDesc3D.kinematic()
        expect(dynDesc.type).toEqual(BodyType3D.DYNAMIC)
        expect(fixDesc.type).toEqual(BodyType3D.STATIC)
        expect(kinDesc.type).toEqual(BodyType3D.KINEMATIC)

        val b1 = world.createRigidBody(dynDesc)
        val b2 = world.createRigidBody(kinDesc)
        b1.rotation = qZ45
        val tf = Transform3D()
        tf.copy(b1.transform)
        expect(tf.rotation).toEqual(b1.rotation)
        expect(TriMeshShape3D(emptyList(), intArrayOf()).computeAABB(Transform3D()).min).toEqual(Vec3.ZERO)
        expect(AABB3D().min).toEqual(Vec3.ZERO)

        val jSph = SphericalJoint3D(b1, b2)
        val jHinge = HingeJoint3D(b1, b2)
        val jFixed = FixedJoint3D(b1, b2)
        val jSlider = SliderJoint3D(b1, b2)
        val jSpring = SpringJoint3D(b1, b2)
        world.addJoint(jSph)
        world.addJoint(jHinge)
        world.addJoint(jFixed)
        world.addJoint(jSlider)
        world.addJoint(jSpring)
        world.step(1f / 60f)

        // 10. PhysicsDebugDraw3D with sleeping dynamic body + createFrameStepCallback
        val sleeper = world.createRigidBody(RigidBodyDesc3D.dynamic(250f, 0f, 0f).apply { awake = false })
        sleeper.attachCollider(ColliderDesc3D(SphereShape3D(0.3f), density = 1f))
        val dbg = W10DebugDraw3D()
        var steps = 0
        val cb = dbg.createFrameStepCallback(world) { steps++ }
        cb(0f)
        cb(0.016f)
        expect(steps).toEqual(2)
        expect(dbg.shapesDrawn > 0).toBe(true)
        expect(dbg.linesDrawn > 0).toBe(true)

        // 11. VulkanComputeBox3DBackend disabled config
        val vkDisabled = VulkanComputeBox3DBackend(World3DConfig(enableVulkan = false))
        expect(vkDisabled.executionMode).toEqual(GpuExecutionMode.SOFTWARE)
        vkDisabled.dispose()

        world.dispose()
    }
}

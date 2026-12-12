package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.ext.box3d.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.box3d.res.R
import com.nexustools.genericui.ext.box3d.res.RC
import com.nexustools.genericui.ext.box3d.res.Resource
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W14DefaultDebugDraw3D : PhysicsDebugDraw3D {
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

private class W14NoOpCollisionListener3D : CollisionEventListener3D

@JestSuite
val wave14Box3dCoverageSuite: JestSuiteNode = jestSuite("Wave14Box3dCoverageTest") {

    it("covers CpuBox3DBackend locks, sensor enter/exit, separated narrowphase pairs, face-axis Sphere-Box, Heightfield/TriMesh misses, and CharacterController3D", timeoutMs = 15_000L) {
        val world = World3D(gravity = Vec3(0f, -9.8f, 0f), config = World3DConfig(enableVulkan = false))
        try {
            val defaultListener = W14NoOpCollisionListener3D()
            world.collisionListener = defaultListener
            expect(world.gravity.y < 0f).toBe(true)
            expect(world.config.enableVulkan).toBe(false)
            expect(world.velocityIterations).toEqual(8)
            expect(world.positionIterations).toEqual(3)

            // 1. Dynamic body with all translation/rotation locks in CPU mode + wake via applyForce
            val lockedDyn = world.createRigidBody(
                RigidBodyDesc3D(
                    type = BodyType3D.DYNAMIC,
                    position = Vec3(0f, 5f, 0f),
                    linearVelocity = Vec3(3f, 4f, 5f),
                    angularVelocity = Vec3(1f, 2f, 3f),
                    lockTranslationsX = true,
                    lockTranslationsY = true,
                    lockTranslationsZ = true,
                    lockRotationsX = true,
                    lockRotationsY = true,
                    lockRotationsZ = true,
                    awake = false,
                    userData = "locked"
                )
            )
            lockedDyn.attachCollider(ColliderDesc3D(BoxShape3D()))
            lockedDyn.applyForce(Vec3(10f, 0f, 0f), wake = true)
            expect(lockedDyn.isAwake).toBe(true)

            // 2. Sensor enter & exit in CPU mode + default CollisionEventListener3D methods
            val sensorBody = world.createRigidBody(RigidBodyDesc3D.fixed(10f, 0f, 0f))
            val sensorCol = sensorBody.attachCollider(ColliderDesc3D(SphereShape3D(1.0f), isSensor = true, density = 1f))
            val movingBody = world.createRigidBody(RigidBodyDesc3D.dynamic(10f, 0f, 0f))
            val movingCol = movingBody.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), density = 1f))
            world.step(1f / 60f) // triggers onSensorEnter
            movingBody.position.set(50f, 0f, 0f)
            world.step(1f / 60f) // triggers onSensorExit

            // Dynamic body with sensor collider only (zero dynamic mass)
            val sensorOnlyDyn = world.createRigidBody(RigidBodyDesc3D.dynamic(60f, 0f, 0f))
            sensorOnlyDyn.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), isSensor = true, density = 1f))
            expect(sensorOnlyDyn.invMass).toEqual(1f)
            expect(sensorOnlyDyn.mass).toEqual(1f)

            // 3. Separated narrowphase pairs via world.computeManifold (covers distSq >= radSum*radSum returns)
            val bFarA = world.createRigidBody(RigidBodyDesc3D.fixed(100f, 0f, 0f))
            val bFarB = world.createRigidBody(RigidBodyDesc3D.fixed(110f, 0f, 0f))
            val sphFarA = bFarA.attachCollider(ColliderDesc3D(SphereShape3D(0.5f)))
            val sphFarB = bFarB.attachCollider(ColliderDesc3D(SphereShape3D(0.5f)))
            val boxFarB = bFarB.attachCollider(ColliderDesc3D(BoxShape3D(0.5f, 0.5f, 0.5f)))
            val capFarA = bFarA.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.25f)))
            val capFarB = bFarB.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.25f)))
            expect(world.computeManifold(sphFarA, sphFarB)).toBeNull()
            expect(world.computeManifold(sphFarA, boxFarB)).toBeNull()
            expect(world.computeManifold(capFarA, sphFarB)).toBeNull()
            expect(world.computeManifold(capFarA, capFarB)).toBeNull()

            // 4. Sphere deep inside Box near X, Y, Z faces (dx/dy/dz closest face branches)
            val bigBoxBody = world.createRigidBody(RigidBodyDesc3D.fixed(200f, 0f, 0f))
            val bigBoxCol = bigBoxBody.attachCollider(ColliderDesc3D(BoxShape3D(2f, 2f, 2f)))
            val sphX = world.createRigidBody(RigidBodyDesc3D.fixed(201.9f, 0f, 0f)).attachCollider(ColliderDesc3D(SphereShape3D(0.5f)))
            val sphY = world.createRigidBody(RigidBodyDesc3D.fixed(200f, 1.9f, 0f)).attachCollider(ColliderDesc3D(SphereShape3D(0.5f)))
            val sphZ = world.createRigidBody(RigidBodyDesc3D.fixed(200f, 0f, 1.9f)).attachCollider(ColliderDesc3D(SphereShape3D(0.5f)))
            expect(world.computeManifold(bigBoxCol, sphX)).toBeNotNull()
            expect(world.computeManifold(bigBoxCol, sphY)).toBeNotNull()
            expect(world.computeManifold(bigBoxCol, sphZ)).toBeNotNull()

            // 5. Heightfield above (depth <= 0), TriMesh above (bestDepth <= 0), and separated ConvexHull GJK miss (!hit)
            val hfBody = world.createRigidBody(RigidBodyDesc3D.fixed(300f, 0f, 0f))
            val hfCol = hfBody.attachCollider(ColliderDesc3D(HeightfieldShape3D(2, 2, floatArrayOf(0f, 0f, 0f, 0f))))
            val sphHigh = world.createRigidBody(RigidBodyDesc3D.fixed(300f, 5f, 0f)).attachCollider(ColliderDesc3D(SphereShape3D(0.5f)))
            expect(world.computeManifold(hfCol, sphHigh)).toBeNull()

            val meshBody = world.createRigidBody(RigidBodyDesc3D.fixed(320f, 0f, 0f))
            val meshCol = meshBody.attachCollider(
                ColliderDesc3D(
                    TriMeshShape3D(
                        listOf(Vec3(-1f, 0f, -1f), Vec3(1f, 0f, -1f), Vec3(0f, 0f, 1f)),
                        intArrayOf(0, 1, 2)
                    )
                )
            )
            val sphMeshHigh = world.createRigidBody(RigidBodyDesc3D.fixed(320f, 5f, 0f)).attachCollider(ColliderDesc3D(SphereShape3D(0.5f)))
            expect(world.computeManifold(meshCol, sphMeshHigh)).toBeNull()

            val hullPts = listOf(
                Vec3(-0.5f, -0.5f, -0.5f), Vec3(0.5f, -0.5f, -0.5f),
                Vec3(0f, 0.5f, -0.5f), Vec3(0f, 0f, 0.5f)
            )
            val hullA = world.createRigidBody(RigidBodyDesc3D.fixed(350f, 0f, 0f)).attachCollider(ColliderDesc3D(ConvexHullShape3D(hullPts)))
            val hullB = world.createRigidBody(RigidBodyDesc3D.fixed(354f, 0f, 0f)).attachCollider(ColliderDesc3D(ConvexHullShape3D(hullPts)))
            expect(world.computeManifold(hullA, hullB)).toBeNull()

            // 6. CharacterController3D overlapping static box -> push-out & grounded
            val charBody = world.createRigidBody(RigidBodyDesc3D.kinematic(400f, 1.0f, 0f))
            charBody.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.35f)))
            val floorBody = world.createRigidBody(RigidBodyDesc3D.fixed(400f, 0f, 0f))
            floorBody.attachCollider(ColliderDesc3D(BoxShape3D(5f, 0.5f, 5f)))
            val controller = CharacterController3D(charBody)
            expect(controller.body).toBe(charBody)
            expect(controller.maxSlopeAngleRad > 0f).toBe(true)
            expect(controller.maxStepHeight > 0f).toBe(true)
            expect(controller.skinWidth > 0f).toBe(true)
            expect(controller.upDirection).toEqual(Vec3.UNIT_Y)
            controller.moveCharacter(world, Vec3(0f, -0.4f, 0f), 1f / 60f)
            expect(controller.isGrounded).toBe(true)
            expect(controller.groundNormal.y > 0f).toBe(true)

            // 7. Raycast miss (tMin > tMax)
            val missHit = world.raycastClosest(Ray3D(Vec3(400f, -5f, 0f), Vec3(0f, -1f, 0f), 2f))
            expect(missHit).toBeNull()
        } finally {
            world.dispose()
        }
    }

    it("covers data/shape/joint properties, PhysicsDebugDraw3D defaults, Physics3DSolverBackend.dispose, and res/RC/Resource", timeoutMs = 15_000L) {
        val world = World3D(gravity = Vec3(0f, -9.8f, 0f), config = World3DConfig(enableVulkan = false))
        try {
            // Shape default constructors & properties
            val box = BoxShape3D()
            expect(box.halfExtents.x).toEqual(0.5f)
            val sphere = SphereShape3D()
            expect(sphere.radius).toEqual(0.5f)
            val cyl = CylinderShape3D()
            expect(cyl.halfHeight).toEqual(0.5f)
            expect(cyl.radius).toEqual(0.5f)
            val cap = CapsuleShape3D()
            expect(cap.halfHeight).toEqual(0.5f)
            expect(cap.radius).toEqual(0.25f)
            val hull = ConvexHullShape3D(listOf(Vec3(0f, 0f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, 0f, 1f)))
            expect(hull.points.size).toEqual(4)
            val emptyHf = HeightfieldShape3D(0, 0, FloatArray(0))
            expect(emptyHf.rows).toEqual(0)
            expect(emptyHf.cols).toEqual(0)
            expect(emptyHf.heights.size).toEqual(0)
            expect(emptyHf.scale).toEqual(Vec3(1f, 1f, 1f))
            val supNeg = emptyHf.supportPoint(Transform3D(), Vec3(-1f, -1f, -1f))
            val supPos = emptyHf.supportPoint(Transform3D(), Vec3(1f, 1f, 1f))
            expect(supNeg.y).toEqual(0f)
            expect(supPos.y).toEqual(0f)
            expect(supNeg.x.isFinite()).toBe(true)

            // AABB3D.contains
            val aabb = AABB3D(Vec3(-1f, -1f, -1f), Vec3(1f, 1f, 1f))
            expect(aabb.contains(Vec3(0f, 0f, 0f))).toBe(true)
            expect(aabb.contains(Vec3(2f, 0f, 0f))).toBe(false)

            // Math/data default constructors & properties
            val q = Quat3D()
            expect(q.x).toEqual(0f); expect(q.y).toEqual(0f); expect(q.z).toEqual(0f); expect(q.w).toEqual(1f)
            val m = Mat33()
            expect(m.m00).toEqual(1f); expect(m.m11).toEqual(1f); expect(m.m22).toEqual(1f)
            val mpZero = MassProperties3D(0f, Vec3(), Vec3(0f, 0f, 0f))
            expect(mpZero.invMass).toEqual(0f)
            expect(mpZero.invPrincipalInertia).toEqual(Vec3())
            val mpNonZero = MassProperties3D()
            expect(mpNonZero.mass).toEqual(1f)
            expect(mpNonZero.invPrincipalInertia.x).toEqual(1f)

            val cp = ContactPoint3D()
            expect(cp.worldPointA).toEqual(Vec3())
            expect(cp.worldPointB).toEqual(Vec3())
            expect(cp.penetrationDepth).toEqual(0f)
            expect(cp.normalImpulse).toEqual(0f)
            expect(cp.tangentImpulse1).toEqual(0f)
            expect(cp.tangentImpulse2).toEqual(0f)

            val desc = RigidBodyDesc3D()
            expect(desc.type).toEqual(BodyType3D.STATIC)
            expect(desc.position).toEqual(Vec3())
            expect(desc.rotation).toEqual(Quat3D())
            expect(desc.linearVelocity).toEqual(Vec3())
            expect(desc.angularVelocity).toEqual(Vec3())
            expect(desc.linearDamping).toEqual(0.01f)
            expect(desc.angularDamping).toEqual(0.05f)
            expect(desc.gravityScale).toEqual(1f)
            expect(desc.canSleep).toBe(true)
            expect(desc.ccdEnabled).toBe(false)
            expect(desc.lockTranslationsX).toBe(false)
            expect(desc.lockTranslationsZ).toBe(false)
            expect(desc.lockRotationsX).toBe(false)
            expect(desc.lockRotationsY).toBe(false)
            expect(desc.lockRotationsZ).toBe(false)
            expect(desc.userData).toBeNull()

            val colDesc = ColliderDesc3D(box)
            expect(colDesc.density).toEqual(1f)
            expect(colDesc.friction).toEqual(0.5f)
            expect(colDesc.restitution).toEqual(0.1f)
            expect(colDesc.isSensor).toBe(false)
            expect(colDesc.collisionGroups).toEqual(0x0001)
            expect(colDesc.solverGroups).toEqual(0xFFFF)
            expect(colDesc.userData).toBeNull()

            val bodyA = world.createRigidBody(RigidBodyDesc3D.dynamic(0f, 0f, 0f))
            val colA = bodyA.attachCollider(colDesc)
            expect(bodyA.id > 0).toBe(true)
            expect(bodyA.type).toEqual(BodyType3D.DYNAMIC)
            expect(bodyA.linearDamping).toEqual(0.01f)
            expect(bodyA.angularDamping).toEqual(0.05f)
            expect(bodyA.gravityScale).toEqual(1f)
            expect(bodyA.canSleep).toBe(true)
            expect(bodyA.ccdEnabled).toBe(false)
            expect(bodyA.userData).toBeNull()
            expect(bodyA.localCenterOfMass).toEqual(Vec3())
            expect(colA.density).toEqual(1f)
            expect(colA.friction).toEqual(0.5f)
            expect(colA.restitution).toEqual(0.1f)
            expect(colA.isSensor).toBe(false)
            expect(colA.collisionGroups).toEqual(0x0001)
            expect(colA.solverGroups).toEqual(0xFFFF)
            expect(colA.userData).toBeNull()

            val bodyB = world.createRigidBody(RigidBodyDesc3D.fixed(0f, 0f, 0f))
            val colB = bodyB.attachCollider(ColliderDesc3D(sphere))

            val manifold = ContactManifold3D(colA, colB, Vec3.UNIT_Y, listOf(cp))
            expect(manifold.isTouching).toBe(true)

            val ray = Ray3D()
            expect(ray.origin).toEqual(Vec3())
            expect(ray.direction.z).toEqual(-1f)
            val hit = world.raycastClosest(Ray3D(Vec3(0f, 5f, 0f), Vec3(0f, -1f, 0f), 20f))!!
            expect(hit.point.y >= -0.6f).toBe(true)
            expect(hit.normal.y > 0f).toBe(true)

            // Joints with bodyA DYNAMIC + bodyB STATIC, plus dt=0 on SpringJoint3D, and removeRigidBody joint cleanup
            val hinge = HingeJoint3D(bodyA, bodyB)
            expect(hinge.type).toEqual(JointType3D.HINGE)
            expect(hinge.localAnchorA).toEqual(Vec3())
            expect(hinge.localAnchorB).toEqual(Vec3())
            expect(hinge.collideConnected).toBe(false)
            expect(hinge.localAxisA).toEqual(Vec3.UNIT_Y)
            expect(hinge.localAxisB).toEqual(Vec3.UNIT_Y)
            expect(hinge.enableLimits).toBe(false)
            expect(hinge.minAngleRad).toEqual(0f)
            expect(hinge.maxAngleRad).toEqual(0f)
            expect(hinge.enableMotor).toBe(false)
            expect(hinge.motorSpeedRadPerSec).toEqual(0f)
            expect(hinge.maxMotorTorque).toEqual(10f)
            expect(hinge.solvePositionConstraints()).toBe(true)

            val spherical = SphericalJoint3D(bodyA, bodyB)
            expect(spherical.solvePositionConstraints()).toBe(true)

            val slider = SliderJoint3D(bodyA, bodyB)
            expect(slider.localAxisA).toEqual(Vec3.UNIT_X)
            expect(slider.enableLimits).toBe(false)
            expect(slider.minDistance).toEqual(-1f)
            expect(slider.maxDistance).toEqual(1f)
            expect(slider.enableMotor).toBe(false)
            expect(slider.targetLinearVelocity).toEqual(0f)
            expect(slider.maxMotorForce).toEqual(20f)

            val spring = SpringJoint3D(bodyA, bodyB)
            expect(spring.restLength).toEqual(1f)
            expect(spring.stiffness).toEqual(40f)
            expect(spring.damping).toEqual(4f)
            spring.solveVelocityConstraints(0f)

            world.addJoint(hinge)
            world.addJoint(spherical)
            world.step(1f / 60f)

            // PhysicsDebugDraw3D defaults
            val dbg = W14DefaultDebugDraw3D()
            expect(dbg.dynamicBodyColor.a).toEqual(255)
            expect(dbg.staticBodyColor.a).toEqual(255)
            expect(dbg.sleepingBodyColor.a).toEqual(255)
            expect(dbg.aabbColor.a).toEqual(255)
            expect(dbg.jointColor.a).toEqual(255)
            expect(dbg.contactColor.a).toEqual(255)
            var steppedDt = -1f
            val cb = dbg.createFrameStepCallback(world) { steppedDt = it }
            cb(0.016f)
            expect(steppedDt > 0f).toBe(true)
            expect(dbg.shapesDrawn > 0).toBe(true)
            expect(dbg.linesDrawn > 0).toBe(true)

            // removeRigidBody cleans up attached joints
            world.removeRigidBody(bodyA)
            expect(world.joints.isEmpty()).toBe(true)

            // Physics3DSolverBackend default dispose()
            val noopBackend = object : Physics3DSolverBackend {
                override val executionMode: GpuExecutionMode = GpuExecutionMode.SOFTWARE
                override fun step(world: World3D, dtSeconds: Float) {}
            }
            noopBackend.dispose()

            // Generated R / RC / Resource / GeneratedResourceRegistry
            GeneratedResourceRegistry.ensureInitialized()
            expect(R === Resource).toBe(true)
            expect(RC.drawable === Resource.drawable).toBe(true)
            expect(RC.string === Resource.string).toBe(true)
            expect(RC.color === Resource.color).toBe(true)
            expect(RC.dimen === Resource.dimen).toBe(true)
            expect(RC.integer === Resource.integer).toBe(true)
            expect(RC.bool === Resource.bool).toBe(true)
            expect(RC.raw === Resource.raw).toBe(true)
            expect(RC.font === Resource.font).toBe(true)
            expect(RC.xml === Resource.xml).toBe(true)
            expect(RC.style === Resource.style).toBe(true)
            val strId = ResourceID(0x709F0D01, ResourceType.STRING, "w14_box3d_str")
            val rawId = ResourceID(0x709F0D02, ResourceType.RAW, "w14_box3d_raw")
            expect(Resource.getString(strId)).toEqual("w14_box3d_str")
            expect(RC.getString(strId)).toEqual("w14_box3d_str")
            expect(RC.getString(strId, "arg")).toEqual("w14_box3d_str")
            expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
            expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
            expect(Resource.getInteger(strId)).toEqual(0)
            expect(Resource.getBool(strId)).toBe(false)
            expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
            expect(RC.icon(rawId).startsWith("res://")).toBe(true)
            expect(RC.getDrawable(rawId)).toBeNull()
            expect(Resource.getBytes(rawId)).toBeNull()
            expect(Resource.openReadable(rawId)).toBeNull()
            expect(Resource.openStream(rawId)).toBeNull()
            expect(Resource.getImageBuffer(rawId)).toBeNotNull()
        } finally {
            world.dispose()
        }
    }
}

package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.abs

@JestSuite
val box3DBodyJointsWorldSuite: JestSuiteNode = jestSuite("Box3DBodyJointsWorldTest") {

    it("rigidBodyForcesImpulsesLocksTransformSyncAndWorldRaycastsWork", timeoutMs = 15_000L) {
        val world = World3D(gravity = Vec3(0f, 0f, 0f), config = World3DConfig(enableVulkan = false))
        var syncedY = Float.NaN
        val body = world.createRigidBody(RigidBodyDesc3D.dynamic(1f, 2f, 3f).apply { awake = false }) { updated ->
            syncedY = updated.position.y
        }
        val col = body.attachCollider(ColliderDesc3D(SphereShape3D(1f), density = 1f))
        expect(body.mass > 4f).toBe(true)
        expect(syncedY).toBeCloseTo(2f, 4)

        // wake=false ignores force/impulse on sleeping body
        body.applyForce(Vec3(100f, 0f, 0f), wake = false)
        expect(body.isAwake).toBe(false)
        world.step(1f / 60f)
        expect(body.linearVelocity.x).toEqual(0f)

        // wake=true wakes and applies impulses
        body.applyLinearImpulse(Vec3(body.mass * 3f, 0f, 0f), wake = true)
        expect(body.isAwake).toBe(true)
        expect(body.linearVelocity.x).toBeCloseTo(3f, 3)

        body.applyImpulseAtPoint(Vec3(0f, 2f, 0f), Vec3(2f, 2f, 3f), wake = true)
        expect(body.angularVelocity.z > 0f).toBe(true)

        body.applyForceAtPoint(Vec3(0f, 10f, 0f), Vec3(2f, 2f, 3f), wake = true)
        body.applyTorque(Vec3(0f, 5f, 0f), wake = true)
        world.step(1f / 60f)

        // syncTransform
        body.syncTransform(Vec3(5f, 6f, 7f), Quat3D())
        expect(body.position).toEqual(Vec3(5f, 6f, 7f))

        // Raycast hit & miss
        val hit = world.raycastClosest(Ray3D(Vec3(0f, 6f, 7f), Vec3(1f, 0f, 0f), 20f))
        expect(hit).toBeNotNull()
        expect(hit!!.collider).toBe(col)
        expect(hit.distance).toBeCloseTo(4f, 3)

        val miss = world.raycastClosest(Ray3D(Vec3(0f, 20f, 7f), Vec3(1f, 0f, 0f), 20f))
        expect(miss).toBeNull()

        // Detach collider & sensor-only fallback mass=1
        body.detachCollider(col)
        expect(body.mass).toEqual(1f)

        // Static body ignores forces/impulses
        val stat = world.createRigidBody(RigidBodyDesc3D.fixed(0f, 0f, 0f))
        stat.attachCollider(ColliderDesc3D(BoxShape3D(1f, 1f, 1f)))
        expect(stat.mass).toEqual(0f)
        stat.applyForce(Vec3(10f, 0f, 0f))
        stat.applyForceAtPoint(Vec3(10f, 0f, 0f), Vec3(1f, 0f, 0f))
        stat.applyTorque(Vec3(0f, 10f, 0f))
        stat.applyLinearImpulse(Vec3(10f, 0f, 0f))
        stat.applyImpulseAtPoint(Vec3(10f, 0f, 0f), Vec3(1f, 0f, 0f))
        stat.applyAngularImpulse(Vec3(0f, 10f, 0f))
        expect(stat.linearVelocity).toEqual(Vec3.ZERO)

        // dt <= 0 early return
        val px = body.position.x
        world.step(0f)
        expect(body.position.x).toEqual(px)

        world.dispose()
    }

    it("narrowphaseShapesCollisionListenersAndFilteringWorkAcrossAllShapePairs", timeoutMs = 15_000L) {
        val world = World3D(gravity = Vec3(0f, -10f, 0f), config = World3DConfig(enableVulkan = false))

        // Heightfield floor
        val hfBody = world.createRigidBody(RigidBodyDesc3D.fixed(0f, 0f, 0f))
        hfBody.attachCollider(
            ColliderDesc3D(
                HeightfieldShape3D(3, 3, FloatArray(9) { 0f }, scale = Vec3(10f, 1f, 10f)),
                restitution = 0.5f
            )
        )

        // Sphere on heightfield + sensor
        val sph = world.createRigidBody(RigidBodyDesc3D.dynamic(0f, 0.45f, 0f))
        sph.attachCollider(ColliderDesc3D(SphereShape3D(0.5f), density = 1f, restitution = 0.5f))

        val sensorBody = world.createRigidBody(RigidBodyDesc3D.fixed(0f, 0.45f, 0f))
        sensorBody.attachCollider(ColliderDesc3D(SphereShape3D(0.6f), isSensor = true))

        // TriMesh + Capsule
        val meshBody = world.createRigidBody(RigidBodyDesc3D.fixed(5f, 0f, 0f))
        meshBody.attachCollider(
            ColliderDesc3D(
                TriMeshShape3D(
                    listOf(Vec3(-2f, 0f, -2f), Vec3(2f, 0f, -2f), Vec3(2f, 0f, 2f), Vec3(-2f, 0f, 2f)),
                    intArrayOf(0, 2, 1, 0, 3, 2)
                )
            )
        )
        val cap = world.createRigidBody(RigidBodyDesc3D.dynamic(5f, 0.8f, 0f))
        cap.attachCollider(ColliderDesc3D(CapsuleShape3D(0.4f, 0.3f), density = 1f))

        // Cylinder vs Box (GJK+EPA)
        val boxFloor = world.createRigidBody(RigidBodyDesc3D.fixed(-5f, -0.5f, 0f))
        boxFloor.attachCollider(ColliderDesc3D(BoxShape3D(2f, 0.5f, 2f)))
        val cyl = world.createRigidBody(RigidBodyDesc3D.dynamic(-5f, 0.45f, 0f))
        cyl.attachCollider(ColliderDesc3D(CylinderShape3D(0.5f, 0.4f), density = 1f))

        // Capsule vs Capsule
        val capA = world.createRigidBody(RigidBodyDesc3D.fixed(10f, 0f, 0f))
        capA.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.4f)))
        val capB = world.createRigidBody(RigidBodyDesc3D.dynamic(10.2f, 0.4f, 0f))
        capB.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.4f), density = 1f))

        // Capsule vs Sphere
        val sphCap = world.createRigidBody(RigidBodyDesc3D.dynamic(10.2f, 1.5f, 0f))
        sphCap.attachCollider(ColliderDesc3D(SphereShape3D(0.4f), density = 1f))

        // Disjoint collision/solver groups pass through
        val ghostFloor = world.createRigidBody(RigidBodyDesc3D.fixed(20f, -0.5f, 0f))
        ghostFloor.attachCollider(
            ColliderDesc3D(
                BoxShape3D(2f, 0.5f, 2f),
                collisionGroups = 0x0001,
                solverGroups = 0x0001
            )
        )
        val ghost = world.createRigidBody(RigidBodyDesc3D.dynamic(20f, 0.3f, 0f))
        ghost.attachCollider(
            ColliderDesc3D(
                SphereShape3D(0.5f),
                collisionGroups = 0x0004,
                solverGroups = 0x0008
            )
        )

        var enterCount = 0
        var stayCount = 0
        var exitCount = 0
        var sensorEnterCount = 0
        var sensorExitCount = 0
        world.collisionListener = object : CollisionEventListener3D {
            override fun onCollisionEnter(manifold: ContactManifold3D) { enterCount++ }
            override fun onCollisionStay(manifold: ContactManifold3D) { stayCount++ }
            override fun onCollisionExit(colliderA: Collider3D, colliderB: Collider3D) { exitCount++ }
            override fun onSensorEnter(sensor: Collider3D, other: Collider3D) { sensorEnterCount++ }
            override fun onSensorExit(sensor: Collider3D, other: Collider3D) { sensorExitCount++ }
        }

        repeat(5) { world.step(1f / 60f) }
        expect(enterCount > 0).toBe(true)
        expect(stayCount > 0).toBe(true)
        expect(sensorEnterCount > 0).toBe(true)

        // Move sphere & sensor apart to fire exit events
        sph.position = Vec3(0f, 20f, 0f)
        world.step(1f / 60f)
        expect(exitCount > 0).toBe(true)
        expect(sensorExitCount > 0).toBe(true)
        expect(ghost.position.y < 0.3f).toBe(true)

        world.dispose()
    }

    it("fixedHingeSliderSphericalSpringJointsCharacterControllerAndDebugDrawWork", timeoutMs = 15_000L) {
        val world = World3D(gravity = Vec3(0f, -9.81f, 0f), config = World3DConfig(enableVulkan = false))
        val anchor = world.createRigidBody(RigidBodyDesc3D.fixed(0f, 5f, 0f))
        anchor.attachCollider(ColliderDesc3D(BoxShape3D(0.2f, 0.2f, 0.2f)))

        val fixedBob = world.createRigidBody(RigidBodyDesc3D.dynamic(0.5f, 5f, 0f))
        fixedBob.attachCollider(ColliderDesc3D(BoxShape3D(0.3f, 0.3f, 0.3f), density = 1f))
        val fixedJoint = world.addJoint(FixedJoint3D(anchor, fixedBob, localAnchorA = Vec3(0.5f, 0f, 0f)))

        val hingeArm = world.createRigidBody(RigidBodyDesc3D.dynamic(3f, 5f, 0f))
        hingeArm.attachCollider(ColliderDesc3D(BoxShape3D(0.5f, 0.2f, 0.2f), density = 1f))
        world.addJoint(
            HingeJoint3D(
                anchor,
                hingeArm,
                localAnchorA = Vec3(3f, 0f, 0f),
                enableMotor = true,
                motorSpeedRadPerSec = 4f,
                maxMotorTorque = 20f
            )
        )

        val sliderCart = world.createRigidBody(RigidBodyDesc3D.dynamic(-3f, 5f, 0f))
        sliderCart.attachCollider(ColliderDesc3D(BoxShape3D(0.3f, 0.3f, 0.3f), density = 1f))
        world.addJoint(
            SliderJoint3D(
                anchor,
                sliderCart,
                localAnchorA = Vec3(-3f, 0f, 0f),
                enableMotor = true,
                targetLinearVelocity = 2f,
                maxMotorForce = 30f
            )
        )

        val sphBall = world.createRigidBody(RigidBodyDesc3D.dynamic(0f, 3f, 3f))
        sphBall.attachCollider(ColliderDesc3D(SphereShape3D(0.3f), density = 1f))
        world.addJoint(SphericalJoint3D(anchor, sphBall, localAnchorA = Vec3(0f, 0f, 3f), localAnchorB = Vec3(0f, 2f, 0f)))

        val springBall = world.createRigidBody(RigidBodyDesc3D.dynamic(0f, 1f, -3f))
        springBall.attachCollider(ColliderDesc3D(SphereShape3D(0.3f), density = 1f))
        world.addJoint(
            SpringJoint3D(
                anchor,
                springBall,
                localAnchorA = Vec3(0f, 0f, -3f),
                restLength = 2f,
                stiffness = 60f,
                damping = 4f
            )
        )

        // Character controller on floor
        val floor = world.createRigidBody(RigidBodyDesc3D.fixed(10f, -0.5f, 0f))
        floor.attachCollider(ColliderDesc3D(BoxShape3D(5f, 0.5f, 5f)))
        val charBody = world.createRigidBody(RigidBodyDesc3D.kinematic(10f, 0.9f, 0f))
        charBody.attachCollider(ColliderDesc3D(CapsuleShape3D(0.5f, 0.4f)))
        val controller = CharacterController3D(charBody)

        var colliderDraws = 0
        var lineDraws = 0
        var framesBegan = 0
        var framesEnded = 0
        var stepCallbacks = 0
        val debugDraw = object : PhysicsDebugDraw3D {
            override var showColliders: Boolean = true
            override var showAABBs: Boolean = true
            override var showJoints: Boolean = true
            override var showContacts: Boolean = true

            override fun beginDebugFrame() { framesBegan++ }
            override fun endDebugFrame() { framesEnded++ }
            override fun drawColliderShape(collider: Collider3D, worldTransform: Transform3D, color: RgbaColor) { colliderDraws++ }
            override fun drawLine(start: Vec3, end: Vec3, color: RgbaColor) { lineDraws++ }
        }

        repeat(20) { world.step(1f / 60f) }
        val delta = controller.moveCharacter(world, Vec3(0.2f, -0.1f, 0f), 1f / 60f)
        expect(controller.isGrounded).toBe(true)
        expect(delta.x).toBeCloseTo(0.2f, 2)
        expect(abs(hingeArm.angularVelocity.y) > 0.1f).toBe(true)
        expect(sliderCart.linearVelocity.x > 0.1f).toBe(true)

        val onFrameStep = debugDraw.createFrameStepCallback(world) { stepCallbacks++ }
        onFrameStep(1f / 60f)
        expect(stepCallbacks).toEqual(1)
        expect(framesBegan).toEqual(1)
        expect(framesEnded).toEqual(1)
        expect(colliderDraws > 0).toBe(true)
        expect(lineDraws > 0).toBe(true)

        val prevColliderDraws = colliderDraws
        world.removeJoint(fixedJoint)
        world.removeRigidBody(fixedBob)
        debugDraw.renderWorld(world)
        expect(colliderDraws - prevColliderDraws < prevColliderDraws).toBe(true)

        val shaders = listOf(
            Box3DComputeShaders.INTEGRATE_FORCES_AABB_GLSL,
            Box3DComputeShaders.BROADPHASE_GLSL,
            Box3DComputeShaders.NARROWPHASE_GLSL,
            Box3DComputeShaders.SOLVE_VELOCITY_GLSL,
            Box3DComputeShaders.INTEGRATE_POSITIONS_GLSL,
            Box3DComputeShaders.SOLVE_POSITION_EXPORT_GLSL
        )
        for (glsl in shaders) {
            expect(glsl.contains("#version 450")).toBe(true)
            expect(glsl.contains("void main()")).toBe(true)
        }

        world.dispose()
    }
}

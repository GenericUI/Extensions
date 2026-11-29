package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.ext.gpu.GpuExecutionMode

/**
 * Complete 2D rigid-body physics world (`b2World`) managing [Body2D]s, [Fixture2D]s, [Joint2D]s,
 * broadphase AABB overlap detection, narrowphase collision manifolds, sequential impulse constraint
 * solving, contact callbacks, 2D raycasting, and hardware Vulkan compute acceleration.
 */
class World2D(
    val gravity: Vec2 = Vec2(0f, -9.81f),
    var allowSleeping: Boolean = true,
    val config: World2DConfig = World2DConfig()
) {
    private val _bodies = mutableListOf<Body2D>()
    val bodies: List<Body2D>
        get() = _bodies

    private val _joints = mutableListOf<Joint2D>()
    val joints: List<Joint2D>
        get() = _joints

    private val _contacts = mutableListOf<Contact2D>()
    val contacts: List<Contact2D>
        get() = _contacts

    var contactListener: ContactListener2D? = null

    private val solverBackend: Physics2DSolverBackend = if (config.enableVulkan) {
        VulkanComputeBox2DBackend(config)
    } else {
        CpuBox2DBackend()
    }

    /**
     * Active solver execution mode (`HARDWARE` when Vulkan compute pipelines compiled on a hardware
     * GPU adapter, or `SOFTWARE` for CPU / forced-software fallback).
     */
    val activeSolverExecutionMode: GpuExecutionMode
        get() = solverBackend.executionMode

    internal fun internalContactsMutable(): MutableList<Contact2D> = _contacts

    fun createBody(def: BodyDef2D = BodyDef2D()): Body2D {
        val body = Body2D(def, this)
        _bodies.add(body)
        return body
    }

    fun destroyBody(body: Body2D) {
        _joints.removeAll { it.bodyA === body || it.bodyB === body }
        _contacts.removeAll { it.fixtureA.body === body || it.fixtureB.body === body }
        _bodies.remove(body)
    }

    fun createJoint(def: JointDef2D): Joint2D {
        val joint = when (def.type) {
            JointType2D.REVOLUTE -> RevoluteJoint2D(
                bodyA = def.bodyA,
                bodyB = def.bodyB,
                localAnchorA = def.localAnchorA.clone(),
                localAnchorB = def.localAnchorB.clone(),
                referenceAngle = def.referenceAngle,
                enableLimit = def.enableLimit,
                lowerAngle = def.lowerLimit,
                upperAngle = def.upperLimit,
                enableMotor = def.enableMotor,
                motorSpeed = def.motorSpeed,
                maxMotorTorque = def.maxMotorTorqueOrForce,
                collideConnected = def.collideConnected
            )
            JointType2D.PRISMATIC -> PrismaticJoint2D(
                bodyA = def.bodyA,
                bodyB = def.bodyB,
                localAnchorA = def.localAnchorA.clone(),
                localAnchorB = def.localAnchorB.clone(),
                localAxisA = def.localAxisA.clone(),
                referenceAngle = def.referenceAngle,
                enableLimit = def.enableLimit,
                lowerTranslation = def.lowerLimit,
                upperTranslation = def.upperLimit,
                enableMotor = def.enableMotor,
                motorSpeed = def.motorSpeed,
                maxMotorForce = def.maxMotorTorqueOrForce,
                collideConnected = def.collideConnected
            )
            JointType2D.DISTANCE -> DistanceJoint2D(
                bodyA = def.bodyA,
                bodyB = def.bodyB,
                localAnchorA = def.localAnchorA.clone(),
                localAnchorB = def.localAnchorB.clone(),
                length = def.length,
                stiffness = def.stiffness,
                damping = def.damping,
                collideConnected = def.collideConnected
            )
            JointType2D.WELD -> WeldJoint2D(
                bodyA = def.bodyA,
                bodyB = def.bodyB,
                localAnchorA = def.localAnchorA.clone(),
                localAnchorB = def.localAnchorB.clone(),
                referenceAngle = def.referenceAngle,
                stiffness = def.stiffness,
                damping = def.damping,
                collideConnected = def.collideConnected
            )
            JointType2D.MOUSE -> MouseJoint2D(
                bodyA = def.bodyA,
                bodyB = def.bodyB,
                targetPoint = def.bodyB.getWorldPoint(def.localAnchorB),
                maxForce = def.maxMotorTorqueOrForce.coerceAtLeast(100f),
                stiffness = def.stiffness.coerceAtLeast(5f),
                damping = def.damping.coerceAtLeast(1f)
            )
        }
        joint.userData = def.userData
        _joints.add(joint)
        return joint
    }

    fun addJoint(joint: Joint2D): Joint2D {
        _joints.add(joint)
        return joint
    }

    fun destroyJoint(joint: Joint2D) {
        _joints.remove(joint)
    }

    /**
     * Advances the 2D physics simulation by [timeStepSeconds] using [velocityIterations]
     * and [positionIterations] sequential impulse passes.
     */
    fun step(
        timeStepSeconds: Float,
        velocityIterations: Int = 8,
        positionIterations: Int = 3
    ) {
        solverBackend.step(this, timeStepSeconds, velocityIterations, positionIterations)
    }

    fun rayCast(
        point1: Vec2,
        point2: Vec2,
        callback: (fixture: Fixture2D, point: Vec2, normal: Vec2, fraction: Float) -> Float
    ) {
        val input = RayCastInput2D(point1.clone(), point2.clone(), 1f)
        val output = RayCastOutput2D()
        for (body in _bodies) {
            if (!body.isEnabled) continue
            for (fixture in body.fixtures) {
                if (fixture.rayCast(output, input)) {
                    val fraction = output.fraction
                    val hitPoint = point1 + (point2 - point1) * fraction
                    val nextMax = callback(fixture, hitPoint, output.normal.clone(), fraction)
                    if (nextMax <= 0f) return
                    input.maxFraction = nextMax
                }
            }
        }
    }

    fun queryAABB(aabb: AABB2D, callback: (Fixture2D) -> Boolean) {
        for (body in _bodies) {
            if (!body.isEnabled) continue
            for (fixture in body.fixtures) {
                fixture.updateAABB()
                if (fixture.aabb.overlaps(aabb)) {
                    if (!callback(fixture)) return
                }
            }
        }
    }

    /**
     * Releases any underlying Vulkan compute buffers and pipelines held by this world.
     */
    fun dispose() {
        solverBackend.dispose()
    }
}

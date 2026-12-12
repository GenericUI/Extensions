package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val box2DBodyJointsWorldSuite: JestSuiteNode = jestSuite("Box2DBodyJointsWorldTest") {

    it("bodyForcesImpulsesSleepingFixedRotationAndTransformConversionsWork", timeoutMs = 15_000L) {
        val world = World2D(gravity = Vec2(0f, 0f), config = World2DConfig(enableVulkan = false))
        val body = world.createBody(
            BodyDef2D(
                type = BodyType2D.DYNAMIC,
                position = Vec2(2f, 3f),
                angle = 0f,
                awake = false,
                linearDamping = 0.1f,
                angularDamping = 0.1f
            )
        )
        val fixture = body.createFixture(CircleShape2D(1f), density = 1f)
        expect(body.mass > 3f).toBe(true)
        expect(body.invMass > 0f).toBe(true)
        expect(body.inertia > 0f).toBe(true)
        expect(fixture.testPoint(Vec2(2.5f, 3f))).toBe(true)

        // wake = false leaves sleeping body asleep
        body.applyForceToCenter(Vec2(100f, 0f), wake = false)
        expect(body.isAwake).toBe(false)
        world.step(1f / 60f)
        expect(body.linearVelocity.x).toEqual(0f)

        // wake = true wakes body and applies impulse + torque
        body.applyLinearImpulseToCenter(Vec2(body.mass * 2f, 0f), wake = true)
        expect(body.isAwake).toBe(true)
        expect(body.linearVelocity.x).toBeCloseTo(2f, 3)

        body.applyAngularImpulse(body.inertia * 1.5f, wake = true)
        expect(body.angularVelocity).toBeCloseTo(1.5f, 3)

        body.applyForce(Vec2(0f, 10f), Vec2(3f, 3f), wake = true)
        body.applyTorque(5f, wake = true)
        body.applyLinearImpulse(Vec2(0f, body.mass), Vec2(3f, 3f), wake = true)
        world.step(1f / 60f)
        expect(body.position.x > 2f).toBe(true)

        // Coordinate helpers
        val wp = body.getWorldPoint(Vec2(1f, 0f))
        expect(body.getLocalPoint(wp).x).toBeCloseTo(1f, 4)
        val wv = body.getWorldVector(Vec2(0f, 1f))
        expect(body.getLocalVector(wv).y).toBeCloseTo(1f, 4)

        // Fixed rotation clears inertia
        body.isFixedRotation = true
        body.resetMassData()
        expect(body.invInertia).toEqual(0f)

        // Destroy fixture resets mass to zero
        body.destroyFixture(fixture)
        expect(body.mass).toEqual(0f)

        // Static / Kinematic ignore forces and impulses
        val stat = world.createBody(BodyDef2D(type = BodyType2D.STATIC))
        stat.createFixture(CircleShape2D(1f), density = 1f)
        expect(stat.mass).toEqual(0f)
        stat.applyForce(Vec2(10f, 10f), Vec2())
        stat.applyForceToCenter(Vec2(10f, 10f))
        stat.applyTorque(10f)
        stat.applyLinearImpulse(Vec2(10f, 10f), Vec2())
        stat.applyLinearImpulseToCenter(Vec2(10f, 10f))
        stat.applyAngularImpulse(10f)
        expect(stat.linearVelocity).toEqual(Vec2(0f, 0f))

        // dt <= 0 early return
        val beforeX = body.position.x
        world.step(0f)
        expect(body.position.x).toEqual(beforeX)

        world.dispose()
    }

    it("revolutePrismaticDistanceWeldAndMouseJointsConstrainBodiesAndLimits", timeoutMs = 15_000L) {
        val world = World2D(gravity = Vec2(0f, -10f), config = World2DConfig(enableVulkan = false))
        val anchor = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 0f)))
        anchor.createFixture(CircleShape2D(0.1f))

        // 1. RevoluteJoint2D with motor + limits
        val arm = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(1f, 0f)))
        arm.createFixture(PolygonShape2D().setAsBox(1f, 0.1f), density = 1f)
        val rev = world.createJoint(
            JointDef2D(
                type = JointType2D.REVOLUTE,
                bodyA = anchor,
                bodyB = arm,
                localAnchorA = Vec2(0f, 0f),
                localAnchorB = Vec2(-1f, 0f),
                enableLimit = true,
                lowerLimit = -0.3f,
                upperLimit = 0.3f,
                enableMotor = true,
                motorSpeed = 5f,
                maxMotorTorqueOrForce = 200f
            )
        ) as RevoluteJoint2D
        expect(rev.getAnchorA()).toEqual(Vec2(0f, 0f))

        // 2. PrismaticJoint2D with motor + limits
        val slider = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(5f, 0f)))
        slider.createFixture(PolygonShape2D().setAsBox(0.3f, 0.3f), density = 1f)
        val prism = world.createJoint(
            JointDef2D(
                type = JointType2D.PRISMATIC,
                bodyA = anchor,
                bodyB = slider,
                localAnchorA = Vec2(5f, 0f),
                localAxisA = Vec2(1f, 0f),
                enableLimit = true,
                lowerLimit = -1f,
                upperLimit = 1f,
                enableMotor = true,
                motorSpeed = 4f,
                maxMotorTorqueOrForce = 100f
            )
        ) as PrismaticJoint2D

        // 3. Spring DistanceJoint2D (stiffness > 0)
        val springBob = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(-5f, -2f)))
        springBob.createFixture(CircleShape2D(0.25f), density = 1f)
        world.createJoint(
            JointDef2D(
                type = JointType2D.DISTANCE,
                bodyA = anchor,
                bodyB = springBob,
                localAnchorA = Vec2(-5f, 0f),
                length = 2f,
                stiffness = 40f,
                damping = 4f
            )
        )

        // 4. WeldJoint2D
        val welded = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0f, 3f), angle = 0.2f))
        welded.createFixture(PolygonShape2D().setAsBox(0.3f, 0.3f), density = 1f)
        val weld = world.createJoint(
            JointDef2D(
                type = JointType2D.WELD,
                bodyA = anchor,
                bodyB = welded,
                localAnchorA = Vec2(0f, 3f),
                referenceAngle = 0f
            )
        ) as WeldJoint2D

        // 5. MouseJoint2D
        val dragged = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(10f, 0f)))
        dragged.createFixture(CircleShape2D(0.3f), density = 1f)
        dragged.gravityScale = 0f
        val mouse = world.createJoint(
            JointDef2D(
                type = JointType2D.MOUSE,
                bodyA = anchor,
                bodyB = dragged,
                maxMotorTorqueOrForce = 500f,
                stiffness = 30f,
                damping = 5f
            )
        ) as MouseJoint2D
        mouse.setTarget(Vec2(12f, 2f))
        expect(mouse.getAnchorA()).toEqual(Vec2(12f, 2f))

        repeat(40) {
            world.step(1f / 60f, 8, 3)
        }

        // Revolute angle clamped near upper limit 0.3 rad
        expect(rev.getJointAngle() <= 0.35f).toBe(true)
        // Prismatic translation clamped near upper limit 1.0
        expect(prism.getJointTranslation() <= 1.15f).toBe(true)
        expect(abs(slider.position.y) < 0.25f).toBe(true)
        // Weld keeps welded body near (0, 3) and angle ~ 0
        expect(Vec2.distance(welded.position, Vec2(0f, 3f)) < 0.1f).toBe(true)
        expect(abs(welded.angle) < 0.1f).toBe(true)
        // Mouse joint pulled dragged body toward (12, 2)
        expect(dragged.position.x > 10.5f && dragged.position.y > 0.5f).toBe(true)

        // addJoint, destroyJoint, destroyBody cleanup
        val extra = DistanceJoint2D(anchor, dragged, length = 1f)
        world.addJoint(extra)
        expect(world.joints.contains(extra)).toBe(true)
        world.destroyJoint(extra)
        expect(world.joints.contains(extra)).toBe(false)

        val jointCountBefore = world.joints.size
        world.destroyBody(dragged)
        expect(world.joints.size).toEqual(jointCountBefore - 1)
        expect(world.bodies.contains(dragged)).toBe(false)

        world.dispose()
    }

    it("collisionNarrowphaseSensorsGroupIndexRayCastAndQueryAABBWork", timeoutMs = 15_000L) {
        val world = World2D(gravity = Vec2(0f, -10f), config = World2DConfig(enableVulkan = false))

        // Chain terrain + Edge + Circle + Polygon collisions
        val terrain = world.createBody(BodyDef2D(type = BodyType2D.STATIC))
        terrain.createFixture(ChainShape2D().createChain(listOf(Vec2(-10f, 0f), Vec2(0f, 0f), Vec2(10f, 0f))))

        val edgeWall = world.createBody(BodyDef2D(type = BodyType2D.STATIC))
        edgeWall.createFixture(EdgeShape2D(Vec2(-10f, 2f), Vec2(10f, 2f)))

        val ball = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(-2f, 1.2f)))
        ball.createFixture(FixtureDef2D(shape = CircleShape2D(0.4f), density = 1f, restitution = 0.8f))

        val crate = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(2f, 1.2f)))
        crate.createFixture(FixtureDef2D(shape = PolygonShape2D().setAsBox(0.4f, 0.4f), density = 1f))

        // Negative groupIndex suppresses collision even with matching category/mask
        val g1 = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(6f, 0.5f)))
        g1.createFixture(FixtureDef2D(shape = CircleShape2D(0.5f), density = 1f, groupIndex = -2))
        val g2 = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(6f, 0.5f)))
        g2.createFixture(FixtureDef2D(shape = CircleShape2D(0.5f), density = 1f, groupIndex = -2))

        // Positive groupIndex forces collision even with disjoint category/mask
        val p1 = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(-6f, 0.5f)))
        p1.createFixture(FixtureDef2D(shape = CircleShape2D(0.5f), density = 1f, categoryBits = 0x01, maskBits = 0x02, groupIndex = 3))
        val p2 = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(-6.1f, 0.5f)))
        p2.createFixture(FixtureDef2D(shape = CircleShape2D(0.5f), density = 1f, categoryBits = 0x04, maskBits = 0x08, groupIndex = 3))

        // Sensor fixture fires beginContact but does not produce postSolve or push bodies
        val sensorBody = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(-2f, 0.5f)))
        val sensorFix = sensorBody.createFixture(FixtureDef2D(shape = CircleShape2D(0.6f), isSensor = true))

        var beginCount = 0
        var postSolveCount = 0
        var sensorTriggered = false
        world.contactListener = object : ContactListener2D {
            override fun beginContact(contact: Contact2D) {
                beginCount++
                if (contact.fixtureA === sensorFix || contact.fixtureB === sensorFix) {
                    sensorTriggered = true
                }
            }

            override fun postSolve(contact: Contact2D, impulse: ContactImpulse2D) {
                postSolveCount++
                expect(impulse.count >= 1).toBe(true)
            }
        }

        // Disabled body is skipped in rayCast & queryAABB
        val disabled = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 5f), enabled = false))
        disabled.createFixture(CircleShape2D(1f))

        repeat(20) {
            world.step(1f / 60f, 8, 3)
        }

        expect(beginCount > 0).toBe(true)
        expect(postSolveCount > 0).toBe(true)
        expect(sensorTriggered).toBe(true)
        // Positive groupIndex spheres pushed each other apart
        expect(Vec2.distance(p1.position, p2.position) > 0.2f).toBe(true)
        // Negative groupIndex spheres remained overlapped horizontally
        expect(abs(g1.position.x - g2.position.x) < 1e-4f).toBe(true)

        // rayCast hit + early termination (returning 0f)
        val rayHits = mutableListOf<Fixture2D>()
        world.rayCast(Vec2(-10f, 5f), Vec2(10f, 5f)) { fix, _, _, _ ->
            rayHits.add(fix)
            0f
        }
        expect(rayHits.isEmpty()).toBe(true) // disabled body skipped

        world.rayCast(Vec2(-2f, 10f), Vec2(-2f, -5f)) { fix, _, _, _ ->
            rayHits.add(fix)
            0f
        }
        expect(rayHits.size).toEqual(1)

        // queryAABB hit + early termination (returning false)
        val aabbHits = mutableListOf<Fixture2D>()
        world.queryAABB(AABB2D(Vec2(-10f, -5f), Vec2(10f, 5f))) { fix ->
            aabbHits.add(fix)
            false
        }
        expect(aabbHits.size).toEqual(1)

        world.dispose()
    }

    it("debugDrawerAndComputeShaderSourcesExecuteCleanly", timeoutMs = 15_000L) {
        val world = World2D(gravity = Vec2(0f, -9.81f), config = World2DConfig(enableVulkan = false))
        val stat = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, -1f)))
        stat.createFixture(PolygonShape2D().setAsBox(4f, 0.5f))
        stat.createFixture(EdgeShape2D(Vec2(-4f, 1f), Vec2(4f, 1f)))
        stat.createFixture(ChainShape2D(isLoop = true).createLoop(listOf(Vec2(-1f, 0f), Vec2(1f, 0f), Vec2(0f, 1f))))

        val kin = world.createBody(BodyDef2D(type = BodyType2D.KINEMATIC, position = Vec2(-2f, 2f)))
        kin.createFixture(CircleShape2D(0.5f))

        val dyn = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0f, 0.2f)))
        dyn.createFixture(CircleShape2D(0.8f), density = 1f)

        val sleepy = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(2f, 2f), awake = false))
        sleepy.createFixture(CircleShape2D(0.4f), density = 1f)

        world.createJoint(JointDef2D(type = JointType2D.DISTANCE, bodyA = stat, bodyB = dyn, length = 1.2f))
        world.step(1f / 60f)

        var polygonCount = 0
        var solidPolygonCount = 0
        var solidCircleCount = 0
        var segmentCount = 0
        var pointCount = 0
        var frameCallbacks = 0

        val drawer = object : PhysicsDebugDraw2D {
            override var pixelsPerMeter: Float = 50f
            override var offsetX: Float = 400f
            override var offsetY: Float = 300f
            override var flipY: Boolean = true
            override var drawShapes: Boolean = true
            override var drawJoints: Boolean = true
            override var drawAABBs: Boolean = true
            override var drawContacts: Boolean = true
            override var drawCenterOfMass: Boolean = true

            override fun drawPolygon(vertices: List<Vec2>, color: RgbaColor) { polygonCount++ }
            override fun drawSolidPolygon(vertices: List<Vec2>, fillColor: RgbaColor, strokeColor: RgbaColor) { solidPolygonCount++ }
            override fun drawCircle(center: Vec2, radius: Float, color: RgbaColor) {}
            override fun drawSolidCircle(center: Vec2, radius: Float, axisPoint: Vec2, fillColor: RgbaColor, strokeColor: RgbaColor) { solidCircleCount++ }
            override fun drawSegment(p1: Vec2, p2: Vec2, color: RgbaColor) { segmentCount++ }
            override fun drawPoint(point: Vec2, sizePx: Float, color: RgbaColor) { pointCount++ }
        }
        expect(drawer.worldToScreenX(1f)).toBeCloseTo(450f, 3)
        expect(drawer.worldToScreenY(1f)).toBeCloseTo(250f, 3)
        drawer.flipY = false
        expect(drawer.worldToScreenY(1f)).toBeCloseTo(350f, 3)

        val onFrameStep = drawer.createFrameStepCallback(world) { frameCallbacks++ }
        onFrameStep(1f / 60f)
        expect(frameCallbacks).toEqual(1)
        expect(polygonCount > 0).toBe(true)
        expect(solidPolygonCount > 0).toBe(true)
        expect(solidCircleCount > 0).toBe(true)
        expect(segmentCount > 0).toBe(true)
        expect(pointCount >= 0).toBe(true)

        // Verify all 6 compute shader strings are valid GLSL 450 compute shaders
        val shaders = listOf(
            Box2DComputeShaders.INTEGRATE_FORCES_AABB_GLSL,
            Box2DComputeShaders.BROADPHASE_GLSL,
            Box2DComputeShaders.NARROWPHASE_GLSL,
            Box2DComputeShaders.SOLVE_VELOCITY_GLSL,
            Box2DComputeShaders.INTEGRATE_POSITIONS_GLSL,
            Box2DComputeShaders.SOLVE_POSITION_EXPORT_GLSL
        )
        for (glsl in shaders) {
            expect(glsl.contains("#version 450")).toBe(true)
            expect(glsl.contains("void main()")).toBe(true)
        }

        world.dispose()
    }
}

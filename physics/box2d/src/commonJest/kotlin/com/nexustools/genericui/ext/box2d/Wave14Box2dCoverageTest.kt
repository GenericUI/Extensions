package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.ext.box2d.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.box2d.res.R
import com.nexustools.genericui.ext.box2d.res.RC
import com.nexustools.genericui.ext.box2d.res.Resource
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W14DefaultDebugDraw2D : PhysicsDebugDraw2D {
    override var pixelsPerMeter: Float = 50f
    override var offsetX: Float = 10f
    override var offsetY: Float = 20f
    override var flipY: Boolean = false
    override var drawShapes: Boolean = true
    override var drawJoints: Boolean = true
    override var drawAABBs: Boolean = true
    override var drawContacts: Boolean = true
    override var drawCenterOfMass: Boolean = true

    var drawn = 0

    override fun drawPolygon(vertices: List<Vec2>, color: RgbaColor) { drawn++ }
    override fun drawSolidPolygon(vertices: List<Vec2>, fillColor: RgbaColor, strokeColor: RgbaColor) { drawn++ }
    override fun drawCircle(center: Vec2, radius: Float, color: RgbaColor) { drawn++ }
    override fun drawSolidCircle(
        center: Vec2,
        radius: Float,
        axisPoint: Vec2,
        fillColor: RgbaColor,
        strokeColor: RgbaColor
    ) { drawn++ }
    override fun drawSegment(p1: Vec2, p2: Vec2, color: RgbaColor) { drawn++ }
    override fun drawPoint(point: Vec2, sizePx: Float, color: RgbaColor) { drawn++ }
}

private class W14NoOpContactListener2D : ContactListener2D

@JestSuite
val wave14Box2dCoverageSuite: JestSuiteNode = jestSuite("Wave14Box2dCoverageTest") {

    it("covers CpuBox2DBackend fixedRotation, degenerate shapes, concentric circles, contact cleanup, and ContactListener2D defaults", timeoutMs = 15_000L) {
        val world = World2D(gravity = Vec2(0f, -9.8f), allowSleeping = true, config = World2DConfig(enableVulkan = false))
        try {
            expect(world.gravity.y < 0f).toBe(true)
            expect(world.allowSleeping).toBe(true)
            expect(world.config.enableVulkan).toBe(false)

            val listener = W14NoOpContactListener2D()
            world.contactListener = listener

            // 1. Dynamic bodies with fixedRotation colliding with offset contact points
            val floor = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, -1f)))
            floor.createFixture(PolygonShape2D().setAsBox(10f, 1f), density = 0f)

            val fixedRotBoxA = world.createBody(
                BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0f, 0.4f), fixedRotation = true, linearVelocity = Vec2(0.5f, -1f), angularVelocity = 2f)
            )
            fixedRotBoxA.createFixture(PolygonShape2D().setAsBox(0.5f, 0.5f), density = 1f)

            val fixedRotBoxB = world.createBody(
                BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0.2f, 1.3f), fixedRotation = true)
            )
            fixedRotBoxB.createFixture(PolygonShape2D().setAsBox(0.5f, 0.5f), density = 1f)

            // 2. Concentric circles (dist <= 1e-6f -> default normal)
            val c1 = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(10f, 0f)))
            c1.createFixture(CircleShape2D(0.5f), density = 1f)
            val c2 = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(10f, 0f)))
            c2.createFixture(CircleShape2D(0.5f), density = 1f)

            // 3. Degenerate polygon (<2 vertices) & zero-length edge vs circle
            val degPolyBody = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(20f, 0f)))
            val degPoly = PolygonShape2D()
            degPolyBody.createFixture(degPoly, density = 0f)
            val nearDegCircle = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(20f, 0f)))
            nearDegCircle.createFixture(CircleShape2D(0.5f), density = 1f)

            val zeroEdgeBody = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(30f, 0f)))
            zeroEdgeBody.createFixture(EdgeShape2D(Vec2(0f, 0f), Vec2(0f, 0f)), density = 0f)
            val nearEdgeCircle = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(30f, 0.1f)))
            nearEdgeCircle.createFixture(CircleShape2D(0.5f), density = 1f)

            // 4. Circle outside polygon AABB-overlap but > radius from face
            val rotBox = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(40f, 0f), angle = 0.785398f))
            rotBox.createFixture(PolygonShape2D().setAsBox(1f, 1f), density = 0f)
            val cornerMissCircle = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(41.35f, 1.35f)))
            cornerMissCircle.createFixture(CircleShape2D(0.2f), density = 1f)

            world.step(1f / 60f)
            expect(world.contacts.isNotEmpty()).toBe(true)

            // destroyBody removes active contacts referencing that body
            world.destroyBody(fixedRotBoxA)
            expect(world.contacts.none { it.fixtureA.body === fixedRotBoxA || it.fixtureB.body === fixedRotBoxA }).toBe(true)

            // 5. Body2D wake=true on sleeping dynamic body for all force/torque/impulse helpers
            val sleeper = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(50f, 0f), awake = false))
            sleeper.createFixture(CircleShape2D(0.5f), density = 1f)
            expect(sleeper.world).toBe(world)
            expect(sleeper.type).toEqual(BodyType2D.DYNAMIC)
            expect(sleeper.linearDamping).toEqual(0f)
            expect(sleeper.angularDamping).toEqual(0f)
            expect(sleeper.isBullet).toBe(false)
            expect(sleeper.isSleepingAllowed).toBe(true)
            expect(sleeper.isEnabled).toBe(true)
            expect(sleeper.userData).toBeNull()

            sleeper.isAwake = false
            sleeper.applyForce(Vec2(1f, 0f), Vec2(50f, 0.1f), wake = true)
            expect(sleeper.isAwake).toBe(true)
            sleeper.isAwake = false
            sleeper.applyForceToCenter(Vec2(1f, 0f), wake = true)
            expect(sleeper.isAwake).toBe(true)
            sleeper.isAwake = false
            sleeper.applyTorque(1f, wake = true)
            expect(sleeper.isAwake).toBe(true)
            sleeper.isAwake = false
            sleeper.applyLinearImpulse(Vec2(1f, 0f), Vec2(50f, 0.1f), wake = true)
            expect(sleeper.isAwake).toBe(true)
            sleeper.isAwake = false
            sleeper.applyLinearImpulseToCenter(Vec2(1f, 0f), wake = true)
            expect(sleeper.isAwake).toBe(true)
            sleeper.isAwake = false
            sleeper.applyAngularImpulse(1f, wake = true)
            expect(sleeper.isAwake).toBe(true)

            // 6. CircleShape2D rayCast miss when ray starts past circle or stops before circle (a out of 0..maxFraction*rr)
            val rcOut = RayCastOutput2D()
            val circleShape = CircleShape2D(0.5f)
            val rcIn = RayCastInput2D(p1 = Vec2(-5f, 0f), p2 = Vec2(-2f, 0f), maxFraction = 1f)
            expect(circleShape.rayCast(rcOut, rcIn, Transform2D())).toBe(false)
        } finally {
            world.dispose()
        }
    }

    it("covers data/def/joint/shape properties, PhysicsDebugDraw2D defaults, Physics2DSolverBackend.dispose, and res/RC/Resource", timeoutMs = 15_000L) {
        val world = World2D(gravity = Vec2(0f, 0f), config = World2DConfig(enableVulkan = false))
        try {
            val bDef = BodyDef2D()
            expect(bDef.type).toEqual(BodyType2D.STATIC)
            expect(bDef.angle).toEqual(0f)
            expect(bDef.angularVelocity).toEqual(0f)
            expect(bDef.linearDamping).toEqual(0f)
            expect(bDef.angularDamping).toEqual(0f)
            expect(bDef.allowSleep).toBe(true)
            expect(bDef.awake).toBe(true)
            expect(bDef.fixedRotation).toBe(false)
            expect(bDef.bullet).toBe(false)
            expect(bDef.enabled).toBe(true)
            expect(bDef.gravityScale).toEqual(1f)
            expect(bDef.userData).toBeNull()

            val fDef = FixtureDef2D()
            expect(fDef.shape.type).toEqual(ShapeType2D.CIRCLE)
            expect(fDef.density).toEqual(1f)
            expect(fDef.friction).toEqual(0.2f)
            expect(fDef.restitution).toEqual(0f)
            expect(fDef.isSensor).toBe(false)
            expect(fDef.categoryBits).toEqual(0x0001)
            expect(fDef.maskBits).toEqual(0xFFFF)
            expect(fDef.groupIndex).toEqual(0)
            expect(fDef.userData).toBeNull()

            val bStaticA = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 0f)))
            val bStaticB = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 0f)))
            val bKin = world.createBody(BodyDef2D(type = BodyType2D.KINEMATIC, position = Vec2(2f, 0f)))
            val bDyn = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(4f, 0f)))
            val bSleep = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(6f, 0f), awake = false))

            val fA = bStaticA.createFixture(fDef)
            val fB = bStaticB.createFixture(FixtureDef2D(PolygonShape2D()))
            bKin.createFixture(ChainShape2D().createLoop(listOf(Vec2(0f, 0f), Vec2(1f, 0f), Vec2(0f, 1f))))
            bDyn.createFixture(ChainShape2D(listOf(Vec2(0f, 0f)), isLoop = true))
            bSleep.createFixture(CircleShape2D(0.5f), density = 1f)

            expect(fA.density).toEqual(1f)
            expect(fA.friction).toEqual(0.2f)
            expect(fA.restitution).toEqual(0f)
            expect(fA.isSensor).toBe(false)
            expect(fA.categoryBits).toEqual(0x0001)
            expect(fA.maskBits).toEqual(0xFFFF)
            expect(fA.groupIndex).toEqual(0)
            expect(fA.userData).toBeNull()

            val contact = Contact2D(fA, fB)
            expect(contact.isTouching).toBe(true)
            expect(contact.isEnabled).toBe(true)
            expect(contact.friction >= 0f).toBe(true)
            expect(contact.restitution >= 0f).toBe(true)
            expect(contact.tangentSpeed).toEqual(0f)

            val impulse = ContactImpulse2D()
            expect(impulse.normalImpulses.size).toEqual(2)
            expect(impulse.tangentImpulses.size).toEqual(2)
            expect(impulse.count).toEqual(0)

            val manifold = Manifold2D()
            expect(manifold.penetrationDepth).toEqual(0f)
            val mat = Mat22()
            expect(mat.ey.y).toEqual(1f)
            val rot = Rot()
            expect(rot.s).toEqual(0f); expect(rot.c).toEqual(1f)
            val md = MassData2D()
            expect(md.mass).toEqual(0f); expect(md.inertia).toEqual(0f)

            val jDef = JointDef2D(bodyA = bStaticA, bodyB = bDyn)
            expect(jDef.type).toEqual(JointType2D.DISTANCE)
            expect(jDef.bodyA).toBe(bStaticA)
            expect(jDef.bodyB).toBe(bDyn)
            expect(jDef.referenceAngle).toEqual(0f)
            expect(jDef.collideConnected).toBe(false)
            expect(jDef.length).toEqual(1f)
            expect(jDef.minLength).toEqual(0f)
            expect(jDef.maxLength).toEqual(Float.MAX_VALUE)
            expect(jDef.stiffness).toEqual(0f)
            expect(jDef.damping).toEqual(0f)
            expect(jDef.enableLimit).toBe(false)
            expect(jDef.lowerLimit).toEqual(0f)
            expect(jDef.upperLimit).toEqual(0f)
            expect(jDef.enableMotor).toBe(false)
            expect(jDef.motorSpeed).toEqual(0f)
            expect(jDef.maxMotorTorqueOrForce).toEqual(0f)
            expect(jDef.userData).toBeNull()

            val djZero = DistanceJoint2D(bStaticA, bStaticB)
            expect(djZero.type).toEqual(JointType2D.DISTANCE)
            expect(djZero.collideConnected).toBe(false)
            expect(djZero.userData).toBeNull()
            expect(djZero.localAnchorA).toEqual(Vec2())
            expect(djZero.localAnchorB).toEqual(Vec2())
            expect(djZero.length).toEqual(0f)
            expect(djZero.stiffness).toEqual(0f)
            expect(djZero.damping).toEqual(0f)
            djZero.solveVelocityConstraints(0.016f) // currentLen < 1e-6f
            djZero.solvePositionConstraints() // invMassSum <= 0f
            val djAligned = DistanceJoint2D(bStaticA, bDyn, length = 4f)
            expect(djAligned.solvePositionConstraints()).toBe(true)

            val wj = WeldJoint2D(bStaticA, bDyn)
            expect(wj.localAnchorA).toEqual(Vec2())
            expect(wj.localAnchorB).toEqual(Vec2())
            expect(wj.referenceAngle).toEqual(0f)
            expect(wj.stiffness).toEqual(0f)
            expect(wj.damping).toEqual(0f)

            val pj = PrismaticJoint2D(bStaticA, bDyn)
            expect(pj.localAnchorA).toEqual(Vec2())
            expect(pj.localAnchorB).toEqual(Vec2())
            expect(pj.localAxisA.x).toEqual(1f)
            expect(pj.referenceAngle).toEqual(0f)
            expect(pj.enableLimit).toBe(false)
            expect(pj.lowerTranslation).toEqual(0f)
            expect(pj.upperTranslation).toEqual(0f)
            expect(pj.enableMotor).toBe(false)
            expect(pj.motorSpeed).toEqual(0f)
            expect(pj.maxMotorForce).toEqual(0f)

            val rj = RevoluteJoint2D(bStaticA, bDyn)
            expect(rj.localAnchorA).toEqual(Vec2())
            expect(rj.localAnchorB).toEqual(Vec2())
            expect(rj.referenceAngle).toEqual(0f)
            expect(rj.enableLimit).toBe(false)
            expect(rj.lowerAngle).toEqual(0f)
            expect(rj.upperAngle).toEqual(0f)
            expect(rj.enableMotor).toBe(false)
            expect(rj.motorSpeed).toEqual(0f)
            expect(rj.maxMotorTorque).toEqual(0f)

            val mj = MouseJoint2D(bStaticA, bStaticB)
            expect(mj.maxForce).toEqual(1000f)
            expect(mj.stiffness).toEqual(25f)
            expect(mj.damping).toEqual(5f)
            expect(mj.target).toEqual(Vec2())
            expect(mj.localAnchorB).toEqual(Vec2())
            mj.solveVelocityConstraints(0f)

            // PhysicsDebugDraw2D defaults
            val dbg = W14DefaultDebugDraw2D()
            expect(dbg.staticBodyColor.a).toEqual(255)
            expect(dbg.kinematicBodyColor.a).toEqual(255)
            expect(dbg.dynamicBodyColor.a).toEqual(255)
            expect(dbg.sleepingBodyColor.a).toEqual(200)
            expect(dbg.aabbColor.a).toEqual(180)
            expect(dbg.jointColor.a).toEqual(255)
            expect(dbg.contactColor.a).toEqual(255)
            expect(dbg.worldToScreenX(1f)).toEqual(60f)
            expect(dbg.worldToScreenY(1f)).toEqual(70f)
            dbg.flipY = true
            expect(dbg.worldToScreenY(1f)).toEqual(-30f)
            world.addJoint(djAligned)
            dbg.renderWorld(world)
            expect(dbg.drawn > 0).toBe(true)

            // Physics2DSolverBackend default dispose()
            val noopBackend = object : Physics2DSolverBackend {
                override val executionMode: GpuExecutionMode = GpuExecutionMode.SOFTWARE
                override fun step(world: World2D, timeStepSeconds: Float, velocityIterations: Int, positionIterations: Int) {}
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
            val strId = ResourceID(0x709F0D11, ResourceType.STRING, "w14_box2d_str")
            val rawId = ResourceID(0x709F0D12, ResourceType.RAW, "w14_box2d_raw")
            expect(Resource.getString(strId)).toEqual("w14_box2d_str")
            expect(RC.getString(strId)).toEqual("w14_box2d_str")
            expect(RC.getString(strId, "arg")).toEqual("w14_box2d_str")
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

package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W12DebugDraw2D : PhysicsDebugDraw2D {
    override var pixelsPerMeter: Float = 50f
    override var offsetX: Float = 0f
    override var offsetY: Float = 0f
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

private class W12DummyShape2D : Shape2D(ShapeType2D.CIRCLE) {
    override fun clone(): Shape2D = W12DummyShape2D()
    override fun testPoint(xf: Transform2D, p: Vec2): Boolean = false
    override fun rayCast(output: RayCastOutput2D, input: RayCastInput2D, transform: Transform2D): Boolean = false
    override fun computeAABB(aabb: AABB2D, xf: Transform2D) {}
    override fun computeMass(density: Float): MassData2D = MassData2D()
}

@JestSuite
val wave12Box2DCoverageSuite: JestSuiteNode = jestSuite("Wave12Box2DCoverageTest") {

    it("covers CpuBox2DBackend Edge-vs-Edge and Chain-vs-Edge null returns, MouseJoint2D impulse clamp, default data constructors, and PhysicsDebugDraw2D defaults", timeoutMs = 15_000L) {
        val world = World2D(gravity = Vec2(0f, 0f), config = World2DConfig(enableVulkan = false))
        try {
            // 1. Edge vs Edge (null in collideShapes) & Chain vs Edge (null in collideChainOther)
            val edgeA = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 0f)))
            val fixEdgeA = edgeA.createFixture(EdgeShape2D(Vec2(-1f, 0f), Vec2(1f, 0f)), density = 0f)

            val edgeB = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0f, 0f)))
            val fixEdgeB = edgeB.createFixture(EdgeShape2D(Vec2(0f, -1f), Vec2(0f, 1f)), density = 1f)

            val chainBody = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 0f)))
            chainBody.createFixture(ChainShape2D(listOf(Vec2(-1f, -1f), Vec2(1f, 1f))), density = 0f)

            // 2. MouseJoint2D impulse clamp (mag > maxImpulse)
            val anchorBody = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(10f, 0f)))
            val pulledBody = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(10f, 0f)))
            pulledBody.createFixture(CircleShape2D(0.5f), density = 1f)
            val mj = MouseJoint2D(anchorBody, pulledBody, maxForce = 0.01f, stiffness = 500f, damping = 1f)
            mj.setTarget(Vec2(100f, 0f))
            world.addJoint(mj)

            world.step(1f / 60f)
            expect(pulledBody.linearVelocity.x > 0f).toBe(true)

            // 3. Default constructors & properties: Manifold2D.pointCount, Mat22(), MassData2D(), Contact2D(), RayCastInput2D(), Shape2D()
            val manifold = Manifold2D()
            expect(manifold.pointCount).toEqual(0)
            val mat = Mat22()
            expect(mat.ex.x).toEqual(1f)
            val mass = MassData2D()
            expect(mass.inertia).toEqual(0f)
            val contact = Contact2D(fixEdgeA, fixEdgeB)
            expect(contact.isTouching).toBe(true)
            val rcIn = RayCastInput2D()
            expect(rcIn.maxFraction).toEqual(1f)
            val dummyShape = W12DummyShape2D()
            expect(dummyShape.radius).toEqual(0.01f)

            // 4. PhysicsDebugDraw2D default createFrameStepCallback(world)
            val dbg = W12DebugDraw2D()
            val stepCb = dbg.createFrameStepCallback(world)
            stepCb(0.016f)
            expect(dbg.drawn > 0).toBe(true)
        } finally {
            world.dispose()
        }
    }

    it("covers VulkanComputeBox2DBackend ChainShape2D and BodyType2D.KINEMATIC packing", timeoutMs = 15_000L) {
        val world = World2D(
            gravity = Vec2(0f, -9.8f),
            config = World2DConfig(enableVulkan = true, forceSoftware = false, gpuBodyThreshold = 1)
        )
        try {
            val kinBody = world.createBody(BodyDef2D(type = BodyType2D.KINEMATIC, position = Vec2(0f, 2f)))
            kinBody.createFixture(CircleShape2D(0.5f), density = 1f)

            val chainBody = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 0f)))
            chainBody.createFixture(ChainShape2D(listOf(Vec2(-5f, 0f), Vec2(5f, 0f))), density = 0f)

            val dynBody = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0f, 1f)))
            dynBody.createFixture(PolygonShape2D().setAsBox(0.5f, 0.5f), density = 1f)

            world.step(1f / 60f)
            expect(world.bodies.size).toEqual(3)
        } finally {
            world.dispose()
        }
    }
}

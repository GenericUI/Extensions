package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W10ContactListener2D : ContactListener2D

private class W10DebugDraw2D : PhysicsDebugDraw2D {
    override var pixelsPerMeter: Float = 50f
    override var offsetX: Float = 0f
    override var offsetY: Float = 0f
    override var flipY: Boolean = false
    override var drawShapes: Boolean = true
    override var drawJoints: Boolean = true
    override var drawAABBs: Boolean = true
    override var drawContacts: Boolean = true
    override var drawCenterOfMass: Boolean = true

    var polygons = 0
    var solidPolygons = 0
    var circles = 0
    var solidCircles = 0
    var segments = 0
    var points = 0

    override fun drawPolygon(vertices: List<Vec2>, color: RgbaColor) { polygons++ }
    override fun drawSolidPolygon(vertices: List<Vec2>, fillColor: RgbaColor, strokeColor: RgbaColor) { solidPolygons++ }
    override fun drawCircle(center: Vec2, radius: Float, color: RgbaColor) { circles++ }
    override fun drawSolidCircle(
        center: Vec2,
        radius: Float,
        axisPoint: Vec2,
        fillColor: RgbaColor,
        strokeColor: RgbaColor
    ) { solidCircles++ }
    override fun drawSegment(p1: Vec2, p2: Vec2, color: RgbaColor) { segments++ }
    override fun drawPoint(point: Vec2, sizePx: Float, color: RgbaColor) { points++ }
}

@JestSuite
val wave10Box2DSuite: JestSuiteNode = jestSuite("Wave10Box2DTest") {

    afterEach {
        GenericUiExtensionRegistry.clear()
    }

    it("covers CpuBox2DBackend shape-pair permutations, center-inside narrowphase, joints, World2D queries, DebugDraw, Config, and Vulkan disabled", timeoutMs = 15_000L) {
        // 1. All missing narrowphase shape-pair orders in CpuBox2DBackend
        val world = World2D(gravity = Vec2(0f, 0f), config = World2DConfig(enableVulkan = false))

        // Circle (bodyA) vs Polygon (bodyB) with circle center INSIDE polygon
        val circleA = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0f, 0f)))
        circleA.createFixture(CircleShape2D(radius = 0.5f), density = 1f)
        val polyB = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0.1f, 0f)))
        polyB.createFixture(PolygonShape2D().setAsBox(1.5f, 1.5f), density = 0f)

        // Circle (bodyA) vs Edge (bodyB) with circle center directly ON edge segment (dist == 0)
        val circleOnEdge = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(10f, 0f)))
        circleOnEdge.createFixture(CircleShape2D(radius = 0.5f), density = 1f)
        val edgeB = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(10f, 0f)))
        edgeB.createFixture(EdgeShape2D(Vec2(-2f, 0f), Vec2(2f, 0f)), density = 0f)

        // Edge (bodyA) vs Polygon (bodyB) and Polygon (bodyA) vs Edge (bodyB)
        val edgeA = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(20f, 0f)))
        edgeA.createFixture(EdgeShape2D(Vec2(-2f, 0f), Vec2(2f, 0f)), density = 0f)
        val polyOverEdge = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(20f, 0.2f)))
        polyOverEdge.createFixture(PolygonShape2D().setAsBox(0.5f, 0.5f), density = 1f)

        val polyFirst = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(30f, 0.2f)))
        polyFirst.createFixture(PolygonShape2D().setAsBox(0.5f, 0.5f), density = 1f)
        val edgeSecond = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(30f, 0f)))
        edgeSecond.createFixture(EdgeShape2D(Vec2(-2f, 0f), Vec2(2f, 0f)), density = 0f)

        // Polygon (bodyA) vs Chain (bodyB), Circle (bodyA) vs Chain (bodyB), Edge (bodyA) vs Chain (bodyB)
        val polyBeforeChain = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(40f, 0.2f)))
        polyBeforeChain.createFixture(PolygonShape2D().setAsBox(0.5f, 0.5f), density = 1f)
        val circleBeforeChain = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(42f, 0.2f)))
        circleBeforeChain.createFixture(CircleShape2D(0.5f), density = 1f)
        val edgeBeforeChain = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(44f, 0f)))
        edgeBeforeChain.createFixture(EdgeShape2D(Vec2(-1f, 0f), Vec2(1f, 0f)), density = 0f)
        val chainAfter = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(41f, 0f)))
        chainAfter.createFixture(ChainShape2D().createChain(listOf(Vec2(-3f, 0f), Vec2(5f, 0f))), density = 0f)

        world.step(1f / 60f, 6, 2)
        expect(world.contacts.any { it.isTouching }).toBe(true)

        // 2. ContactListener2D default methods & Body2D.applyForceToCenter on awake body & PolygonShape2D rayCast inside
        val defaultListener: ContactListener2D = W10ContactListener2D()
        val firstContact = world.contacts.first()
        defaultListener.beginContact(firstContact)
        defaultListener.preSolve(firstContact, Manifold2D())
        defaultListener.postSolve(firstContact, ContactImpulse2D())
        defaultListener.endContact(firstContact)

        circleA.applyForceToCenter(Vec2(1f, 0f))
        val insideBox = PolygonShape2D().setAsBox(2f, 2f)
        val rayOut = RayCastOutput2D()
        expect(insideBox.rayCast(rayOut, RayCastInput2D(Vec2(0f, 0f), Vec2(0.5f, 0f), 1f), Transform2D())).toBe(false)

        // 3. World2D default createBody(), rayCast continuing with fraction, and queryAABB returning true
        val defaultBody = world.createBody()
        expect(defaultBody.type).toEqual(BodyType2D.STATIC)
        var rayHits = 0
        world.rayCast(Vec2(-5f, 0f), Vec2(5f, 0f)) { _, _, _, fraction ->
            rayHits++
            fraction
        }
        expect(rayHits >= 1).toBe(true)
        var aabbHits = 0
        world.queryAABB(AABB2D(Vec2(-50f, -5f), Vec2(50f, 5f))) {
            aabbHits++
            true
        }
        expect(aabbHits >= 5).toBe(true)

        // 4. Joint defaults & lower limit branches (PrismaticJoint2D lowerTranslation & getJointSpeed, RevoluteJoint2D lowerAngle)
        val dyn1 = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0f, 10f)))
        dyn1.createFixture(CircleShape2D(0.3f), density = 1f)
        val dyn2 = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(-2f, 10f), angle = -1.2f))
        dyn2.createFixture(CircleShape2D(0.3f), density = 1f)

        val prism = PrismaticJoint2D(
            bodyA = dyn1,
            bodyB = dyn2,
            enableLimit = true,
            lowerTranslation = -0.5f,
            upperTranslation = 0.5f
        )
        expect(prism.getJointSpeed()).toEqual(0f)
        val rev = RevoluteJoint2D(
            bodyA = dyn1,
            bodyB = dyn2,
            referenceAngle = 0f,
            enableLimit = true,
            lowerAngle = -0.2f,
            upperAngle = 0.2f
        )
        val mouse = MouseJoint2D(dyn1, dyn2)
        val weld = WeldJoint2D(dyn1, dyn2)
        world.addJoint(prism)
        world.addJoint(rev)
        world.addJoint(mouse)
        world.addJoint(weld)
        world.step(1f / 60f, 4, 2)
        expect(CircleShape2D().radius).toEqual(0.5f)

        // 5. PhysicsDebugDraw2D (sleeping, static, kinematic, loop chain, edge, joints, contacts, CoM, frameStepCallback)
        val sleepingDyn = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(60f, 0f), awake = false))
        sleepingDyn.createFixture(CircleShape2D(0.4f), density = 1f)
        val kin = world.createBody(BodyDef2D(type = BodyType2D.KINEMATIC, position = Vec2(62f, 0f)))
        kin.createFixture(ChainShape2D(listOf(Vec2(0f, 0f), Vec2(1f, 0f), Vec2(0f, 1f)), isLoop = true), density = 0f)

        val dbg = W10DebugDraw2D()
        expect(dbg.worldToScreenY(1f)).toEqual(50f)
        dbg.flipY = true
        expect(dbg.worldToScreenY(1f)).toEqual(-50f)
        var stepCbCount = 0
        val stepCb = dbg.createFrameStepCallback(world) { stepCbCount++ }
        stepCb(0f)
        stepCb(0.016f)
        expect(stepCbCount).toEqual(2)
        expect(dbg.solidPolygons > 0).toBe(true)
        expect(dbg.solidCircles > 0).toBe(true)
        expect(dbg.polygons > 0).toBe(true)
        expect(dbg.segments > 0).toBe(true)
        expect(dbg.points > 0).toBe(true)

        // 6. Box2DRuntimeConfig string parsing ("true", "false", "unknown")
        GenericUiExtensionRegistry.setExtensionProperty(Box2DRuntimeConfig.PROPERTY_ENABLE_VULKAN, "true")
        expect(Box2DRuntimeConfig.defaultEnableVulkan()).toBe(true)
        GenericUiExtensionRegistry.setExtensionProperty(Box2DRuntimeConfig.PROPERTY_ENABLE_VULKAN, "false")
        expect(Box2DRuntimeConfig.defaultEnableVulkan()).toBe(false)
        GenericUiExtensionRegistry.setExtensionProperty(Box2DRuntimeConfig.PROPERTY_ENABLE_VULKAN, "maybe")
        expect(Box2DRuntimeConfig.defaultEnableVulkan()).toBe(true)

        // 7. VulkanComputeBox2DBackend disabled config + empty fixtures threshold fallback
        val vkDisabled = VulkanComputeBox2DBackend(World2DConfig(enableVulkan = false))
        expect(vkDisabled.executionMode).toEqual(GpuExecutionMode.SOFTWARE)
        vkDisabled.dispose()

        val emptyBodiesWorld = World2D(
            gravity = Vec2(0f, 0f),
            config = World2DConfig(enableVulkan = true, gpuBodyThreshold = 2)
        )
        emptyBodiesWorld.createBody()
        emptyBodiesWorld.createBody()
        emptyBodiesWorld.step(1f / 60f)
        emptyBodiesWorld.dispose()

        world.dispose()
    }
}

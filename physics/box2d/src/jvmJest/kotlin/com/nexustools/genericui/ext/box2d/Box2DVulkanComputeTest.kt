package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val box2DVulkanComputeSuite: JestSuiteNode = jestSuite("Box2DVulkanComputeTest") {

    fun populateWorld(world: World2D): List<Body2D> {
        val ground = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, -0.5f)))
        ground.createFixture(FixtureDef2D(shape = PolygonShape2D().setAsBox(400f, 0.5f), friction = 0.4f, restitution = 0.1f))

        val dynamicBodies = ArrayList<Body2D>(1000)

        // 5-box vertical polygon stack at origin
        for (s in 0 until 5) {
            val box = world.createBody(
                BodyDef2D(
                    type = BodyType2D.DYNAMIC,
                    position = Vec2(0f, 0.5f + s * 1.0f)
                )
            )
            box.createFixture(
                FixtureDef2D(
                    shape = PolygonShape2D().setAsBox(0.45f, 0.45f),
                    density = 1f,
                    friction = 0.5f,
                    restitution = 0.05f
                )
            )
            dynamicBodies.add(box)
        }

        // Remaining 995 dynamic bodies (mixed circles and polygons) dropping onto ground
        for (i in 5 until 1000) {
            val col = (i - 5) % 50
            val row = (i - 5) / 50
            val x = -120f + col * 5f + (row % 2) * 0.25f
            val y = 1.0f + row * 1.6f
            val body = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(x, y)))
            if (i % 2 == 0) {
                body.createFixture(
                    FixtureDef2D(
                        shape = CircleShape2D(0.35f),
                        density = 1f,
                        friction = 0.3f,
                        restitution = 0.2f
                    )
                )
            } else {
                body.createFixture(
                    FixtureDef2D(
                        shape = PolygonShape2D().setAsBox(0.35f, 0.35f),
                        density = 1f,
                        friction = 0.3f,
                        restitution = 0.2f
                    )
                )
            }
            dynamicBodies.add(body)
        }
        return dynamicBodies
    }

    it("hardware Vulkan compute executes 1000-body 2D physics matching CPU backend within 1e-2f") {
        val gpuWorld = World2D(
            gravity = Vec2(0f, -9.81f),
            config = World2DConfig(enableVulkan = true, forceSoftware = false)
        )
        val cpuWorld = World2D(
            gravity = Vec2(0f, -9.81f),
            config = World2DConfig(enableVulkan = false)
        )
        try {
            expect(gpuWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.HARDWARE)
            expect(cpuWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)

            val gpuBodies = populateWorld(gpuWorld)
            val cpuBodies = populateWorld(cpuWorld)
            expect(gpuBodies.size).toEqual(1000)
            expect(cpuBodies.size).toEqual(1000)

            val dt = 1f / 60f
            repeat(60) {
                gpuWorld.step(dt, velocityIterations = 8, positionIterations = 3)
                cpuWorld.step(dt, velocityIterations = 8, positionIterations = 3)
            }

            for (i in gpuBodies.indices) {
                val gb = gpuBodies[i]
                val cb = cpuBodies[i]
                val dx = abs(gb.position.x - cb.position.x)
                val dy = abs(gb.position.y - cb.position.y)
                val da = abs(gb.angle - cb.angle)
                if (dx >= 1e-2f || dy >= 1e-2f || da >= 1e-2f) {
                    throw AssertionError(
                        "Body $i mismatch: gpu=(${gb.position.x}, ${gb.position.y}, ${gb.angle}) " +
                            "vs cpu=(${cb.position.x}, ${cb.position.y}, ${cb.angle})"
                    )
                }
            }
        } finally {
            gpuWorld.dispose()
            cpuWorld.dispose()
        }
    }

    it("enableVulkan false and forceSoftware true report SOFTWARE and produce matching physics") {
        val disabledWorld = World2D(
            gravity = Vec2(0f, -9.81f),
            config = World2DConfig(enableVulkan = false)
        )
        val forcedSwWorld = World2D(
            gravity = Vec2(0f, -9.81f),
            config = World2DConfig(enableVulkan = true, forceSoftware = true)
        )
        try {
            expect(disabledWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
            expect(forcedSwWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)

            val b1 = populateWorld(disabledWorld)
            val b2 = populateWorld(forcedSwWorld)
            repeat(60) {
                disabledWorld.step(1f / 60f, 8, 3)
                forcedSwWorld.step(1f / 60f, 8, 3)
            }
            for (i in b1.indices) {
                expect(abs(b1[i].position.x - b2[i].position.x) < 1e-4f).toBe(true)
                expect(abs(b1[i].position.y - b2[i].position.y) < 1e-4f).toBe(true)
                expect(abs(b1[i].angle - b2[i].angle) < 1e-4f).toBe(true)
            }
        } finally {
            disabledWorld.dispose()
            forcedSwWorld.dispose()
        }
    }

    it("hardware Vulkan compute handles ChainShape EdgeShape sensors ContactListener joints and threshold fallback") {
        val gpuWorld = World2D(
            gravity = Vec2(0f, -9.81f),
            config = World2DConfig(enableVulkan = true, forceSoftware = false, gpuBodyThreshold = 2)
        )
        try {
            expect(gpuWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.HARDWARE)

            // Early return on dt <= 0 and empty bodies
            gpuWorld.step(0f)
            gpuWorld.step(1f / 60f)

            val ground = gpuWorld.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 0f)))
            ground.createFixture(ChainShape2D().createChain(listOf(Vec2(-10f, 0f), Vec2(0f, 0f), Vec2(10f, 0f))))
            // Single body (< gpuBodyThreshold=2) triggers CPU fallback cleanly
            gpuWorld.step(1f / 60f)

            val wall = gpuWorld.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 0f)))
            wall.createFixture(EdgeShape2D(Vec2(-10f, 5f), Vec2(10f, 5f)))

            val ball = gpuWorld.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0f, 0.35f)))
            ball.createFixture(FixtureDef2D(shape = CircleShape2D(0.5f), density = 1f, restitution = 0.3f))

            val sensor = gpuWorld.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 0.35f)))
            sensor.createFixture(FixtureDef2D(shape = CircleShape2D(0.6f), isSensor = true))

            var beginContacts = 0
            var postSolves = 0
            gpuWorld.contactListener = object : ContactListener2D {
                override fun beginContact(contact: Contact2D) {
                    beginContacts++
                }
                override fun postSolve(contact: Contact2D, impulse: ContactImpulse2D) {
                    postSolves++
                }
            }

            repeat(10) {
                gpuWorld.step(1f / 60f, 4, 2)
            }
            expect(beginContacts > 0).toBe(true)
            expect(postSolves > 0).toBe(true)

            // Hybrid joint-aware GPU stepping path
            val bob = gpuWorld.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(3f, 2f)))
            bob.createFixture(CircleShape2D(0.3f), density = 1f)
            gpuWorld.createJoint(
                JointDef2D(
                    type = JointType2D.DISTANCE,
                    bodyA = ground,
                    bodyB = bob,
                    localAnchorA = Vec2(3f, 4f),
                    length = 2f
                )
            )
            repeat(15) {
                gpuWorld.step(1f / 60f, 4, 2)
            }
            expect(Vec2.distance(Vec2(3f, 4f), bob.position)).toBeCloseTo(2f, 1)
        } finally {
            gpuWorld.dispose()
            gpuWorld.dispose() // idempotent dispose
        }
    }
}

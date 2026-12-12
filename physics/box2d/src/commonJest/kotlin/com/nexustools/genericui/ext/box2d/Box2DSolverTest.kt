package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val box2DSolverSuite: JestSuiteNode = jestSuite("Box2DSolverTest") {

    afterEach {
        GenericUiExtensionRegistry.clear()
    }

    it("Box2DRuntimeConfig defaults enableVulkan to true and honors GenericUiExtensionRegistry") {
        GenericUiExtensionRegistry.clear()
        expect(Box2DRuntimeConfig.defaultEnableVulkan()).toBe(true)
        expect(Box2DRuntimeConfig.defaultPreferGpuProcess()).toBe(false)

        GenericUiExtensionRegistry.setExtensionProperty(Box2DRuntimeConfig.PROPERTY_ENABLE_VULKAN, false)
        GenericUiExtensionRegistry.setExtensionProperty(Box2DRuntimeConfig.PROPERTY_PREFER_GPU_PROCESS, true)
        expect(Box2DRuntimeConfig.defaultEnableVulkan()).toBe(false)
        expect(Box2DRuntimeConfig.defaultPreferGpuProcess()).toBe(true)
    }

    it("disabled Vulkan and forced software report GpuExecutionMode.SOFTWARE") {
        val disabledWorld = World2D(
            gravity = Vec2(0f, -9.81f),
            config = World2DConfig(enableVulkan = false)
        )
        expect(disabledWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
        disabledWorld.dispose()

        val softwareWorld = World2D(
            gravity = Vec2(0f, -9.81f),
            config = World2DConfig(enableVulkan = true, forceSoftware = true)
        )
        expect(softwareWorld.activeSolverExecutionMode).toEqual(GpuExecutionMode.SOFTWARE)
        softwareWorld.dispose()
    }

    it("CpuBox2DBackend solves SAT polygon stacks rotational impulses Filter2D masks and joints") {
        val world = World2D(
            gravity = Vec2(0f, -10f),
            config = World2DConfig(enableVulkan = false)
        )

        val ground = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, -0.5f)))
        ground.createFixture(PolygonShape2D().setAsBox(20f, 0.5f))

        // Off-center box drop onto corner of a static ledge induces rotational angularVelocity
        val ledge = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(-0.6f, 0.5f)))
        ledge.createFixture(PolygonShape2D().setAsBox(0.5f, 0.5f))

        val box = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0.1f, 1.8f)))
        box.createFixture(FixtureDef2D(shape = PolygonShape2D().setAsBox(0.5f, 0.5f), density = 1f, friction = 0.4f))

        // Filter2D mask test: body with disjoint mask passes straight through ground
        val ghost = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(5f, 1.0f)))
        ghost.createFixture(
            FixtureDef2D(
                shape = CircleShape2D(0.5f),
                density = 1f,
                categoryBits = 0x0004,
                maskBits = 0x0008
            )
        )

        // Distance joint pair
        val anchor = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(10f, 5f)))
        anchor.createFixture(CircleShape2D(0.1f))
        val bob = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(12f, 5f)))
        bob.createFixture(CircleShape2D(0.25f), density = 1f)
        world.createJoint(
            JointDef2D(
                type = JointType2D.DISTANCE,
                bodyA = anchor,
                bodyB = bob,
                length = 2f
            )
        )

        repeat(45) {
            world.step(1f / 60f, 8, 3)
        }

        // Off-center impact produced non-zero rotation
        expect(abs(box.angle) > 0.01f).toBe(true)
        // Ghost passed below y = 0 without colliding with ground
        expect(ghost.position.y < -0.5f).toBe(true)
        // Distance joint held bob near radius 2.0 from anchor
        val dist = Vec2.distance(anchor.position, bob.position)
        expect(abs(dist - 2f) < 0.25f).toBe(true)

        world.dispose()
    }
}

package com.nexustools.genericui.ext.box2d.dsl

import com.nexustools.genericui.ext.box2d.BodyType2D
import com.nexustools.genericui.ext.box2d.Vec2
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val box2DDslDepthSuite: JestSuiteNode = jestSuite("Box2DDslDepthTest") {

    it("coversAllDefaultOverloadsNullBlocksAndDirectScopesInBox2DDsl", timeoutMs = 15_000L) {
        // Standalone world2D with all defaults + null block
        val bareWorld = world2D()
        expect(bareWorld.bodies.size).toEqual(0)
        expect(bareWorld.allowSleeping).toBe(true)

        // All default-argument overloads across Box2DWorldDslScope & Box2DBodyDslScope
        val world = world2D(gravity = Vec2(0f, -9.81f)) {
            body(type = BodyType2D.STATIC) // block = null
            staticBody() // all defaults + block = null
            dynamicBody() // all defaults + block = null
            kinematicBody() // all defaults + block = null

            dynamicBody(x = 1f, y = 2f) {
                fixture() // all defaults
                circleFixture() // all defaults
                boxFixture() // all defaults
                edgeFixture(Vec2(-1f, 0f), Vec2(1f, 0f)) // default friction/restitution/density
            }
        }
        expect(world.bodies.size).toEqual(5)
        expect(world.bodies[4].fixtures.size).toEqual(4)
        world.step(1f / 60f)
        world.dispose()
        bareWorld.dispose()
    }
}

package com.nexustools.genericui.ext.box2d.dsl

import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val box2DDslSuite: JestSuiteNode = jestSuite("Box2DDslTest") {

    it("testBox2DDsl") {

        val w = world2D {
            staticBody(x = 0f, y = -5f) {
                boxFixture(halfWidth = 10f, halfHeight = 0.5f, density = 0f)
            }
            dynamicBody(x = 0f, y = 4f) {
                circleFixture(radius = 0.5f, density = 1f, restitution = 0.6f)
            }
        }
        expect(w.bodies.size).toEqual(2)

        val root = buildDiv {
            box2dDebugCanvas(world = w, width = 800, height = 600, id = "b2d-canvas")
        }
        expect(root.children.size).toEqual(1)

    }
}

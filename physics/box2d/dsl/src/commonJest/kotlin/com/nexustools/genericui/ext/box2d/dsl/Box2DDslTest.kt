package com.nexustools.genericui.ext.box2d.dsl

import com.nexustools.genericui.ext.box2d.BodyType2D
import com.nexustools.genericui.ext.box2d.CircleShape2D
import com.nexustools.genericui.ext.box2d.PhysicsDebugDraw2D
import com.nexustools.genericui.ext.box2d.Vec2
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val box2DDslSuite: JestSuiteNode = jestSuite("Box2DDslTest") {

    it("testBox2DDsl", timeoutMs = 15_000L) {
        var drawnCount = 0
        val debugRecorder = object : PhysicsDebugDraw2D {
            override var pixelsPerMeter: Float = 40f
            override var offsetX: Float = 400f
            override var offsetY: Float = 300f
            override var flipY: Boolean = true
            override var drawShapes: Boolean = true
            override var drawJoints: Boolean = true
            override var drawAABBs: Boolean = false
            override var drawContacts: Boolean = true
            override var drawCenterOfMass: Boolean = false

            override fun drawPolygon(vertices: List<Vec2>, color: RgbaColor) { drawnCount++ }
            override fun drawSolidPolygon(vertices: List<Vec2>, fillColor: RgbaColor, strokeColor: RgbaColor) { drawnCount++ }
            override fun drawCircle(center: Vec2, radius: Float, color: RgbaColor) { drawnCount++ }
            override fun drawSolidCircle(center: Vec2, radius: Float, axisPoint: Vec2, fillColor: RgbaColor, strokeColor: RgbaColor) { drawnCount++ }
            override fun drawSegment(p1: Vec2, p2: Vec2, color: RgbaColor) { drawnCount++ }
            override fun drawPoint(point: Vec2, sizePx: Float, color: RgbaColor) { drawnCount++ }
        }

        val w = world2D(gravity = Vec2(0f, -10f), allowSleeping = false) {
            debugDrawer = debugRecorder
            staticBody(x = 0f, y = -5f) {
                boxFixture(halfWidth = 10f, halfHeight = 0.5f, density = 0f, friction = 0.5f)
                edgeFixture(Vec2(-10f, 1f), Vec2(10f, 1f))
            }
            dynamicBody(x = 0f, y = 4f, angle = 0.1f) {
                circleFixture(radius = 0.5f, density = 1f, restitution = 0.6f, isSensor = false)
            }
            kinematicBody(x = 3f, y = 1f) {
                fixture {
                    shape = CircleShape2D(0.4f)
                    isSensor = true
                }
            }
            body(type = BodyType2D.DYNAMIC, x = -2f, y = 2f) {
                boxFixture(halfWidth = 0.3f, halfHeight = 0.3f)
            }
        }
        expect(w.bodies.size).toEqual(4)
        expect(w.allowSleeping).toBe(false)
        expect(w.bodies[0].fixtures.size).toEqual(2)
        expect(w.bodies[2].type).toEqual(BodyType2D.KINEMATIC)
        expect(w.bodies[2].fixtures.first().isSensor).toBe(true)

        val step = debugRecorder.createFrameStepCallback(w)
        step(1f / 60f)
        expect(drawnCount >= 4).toBe(true)
        w.dispose()
    }
}

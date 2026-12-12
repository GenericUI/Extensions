package com.nexustools.genericui.ext.box3d.dsl

import com.nexustools.genericui.ext.box3d.BodyType3D
import com.nexustools.genericui.ext.box3d.Collider3D
import com.nexustools.genericui.ext.box3d.CylinderShape3D
import com.nexustools.genericui.ext.box3d.PhysicsDebugDraw3D
import com.nexustools.genericui.ext.box3d.Transform3D
import com.nexustools.genericui.ext.box3d.Vec3
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val box3DDslSuite: JestSuiteNode = jestSuite("Box3DDslTest") {

    it("testBox3DDsl", timeoutMs = 15_000L) {
        var syncedY = Float.NaN
        var renderedShapes = 0
        val debugRecorder = object : PhysicsDebugDraw3D {
            override var showColliders: Boolean = true
            override var showAABBs: Boolean = false
            override var showJoints: Boolean = true
            override var showContacts: Boolean = true

            override fun drawColliderShape(collider: Collider3D, worldTransform: Transform3D, color: RgbaColor) {
                renderedShapes++
            }

            override fun drawLine(start: Vec3, end: Vec3, color: RgbaColor) {}
        }

        val w = world3D(gravity = Vec3(0f, -9.81f, 0f)) {
            debugRenderer = debugRecorder
            staticRigidBody(x = 0f, y = -2f, z = 0f) {
                boxCollider(hx = 10f, hy = 0.5f, hz = 10f, density = 0f)
            }
            dynamicRigidBody(x = 0f, y = 5f, z = 0f, onTransformUpdated = { body -> syncedY = body.position.y }) {
                sphereCollider(radius = 0.5f, density = 1f)
            }
            kinematicRigidBody(x = 3f, y = 1f, z = 0f) {
                capsuleCollider(halfHeight = 0.5f, radius = 0.25f)
            }
            rigidBody(type = BodyType3D.DYNAMIC, x = -2f, y = 3f, z = 1f) {
                collider(CylinderShape3D(0.5f, 0.3f), isSensor = true) {
                    friction = 0.8f
                }
            }
        }
        expect(w.bodies.size).toEqual(4)
        expect(w.bodies[2].type).toEqual(BodyType3D.KINEMATIC)
        expect(w.bodies[3].colliders.first().isSensor).toBe(true)
        expect(w.bodies[3].colliders.first().friction).toBeCloseTo(0.8f, 4)

        val step = debugRecorder.createFrameStepCallback(w)
        step(1f / 60f)
        expect(syncedY < 5f).toBe(true)
        expect(renderedShapes).toEqual(4)
        w.dispose()
    }
}

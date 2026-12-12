package com.nexustools.genericui.ext.box3d.dsl

import com.nexustools.genericui.ext.box3d.BodyType3D
import com.nexustools.genericui.ext.box3d.SphereShape3D
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val box3DDslDepthSuite: JestSuiteNode = jestSuite("Box3DDslDepthTest") {

    it("coversAllDefaultOverloadsNullBlocksAndScopesInBox3DDsl", timeoutMs = 15_000L) {
        val bareWorld = world3D()
        expect(bareWorld.bodies.size).toEqual(0)

        val world = world3D {
            rigidBody(type = BodyType3D.STATIC) // defaults + null block
            staticRigidBody() // defaults + null block
            dynamicRigidBody() // defaults + null block
            kinematicRigidBody() // defaults + null block

            dynamicRigidBody(x = 0f, y = 4f, z = 0f) {
                collider(SphereShape3D(0.4f)) // all defaults + null block
                boxCollider() // all defaults
                sphereCollider() // all defaults
                capsuleCollider() // all defaults
            }
        }
        expect(world.bodies.size).toEqual(5)
        expect(world.bodies[4].colliders.size).toEqual(4)
        world.step(1f / 60f)
        world.dispose()
        bareWorld.dispose()
    }
}

package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class DefaultNoOpCollisionListener3D : CollisionEventListener3D

@JestSuite
val box3DCoverageGapSuite: JestSuiteNode = jestSuite("Box3DCoverageGapTest") {

    afterEach {
        GenericUiExtensionRegistry.clear()
    }

    it("coversClosestPointOnTriangleVoronoiRegionsTriMeshHeightfieldConvexHullAndDebugDraw", timeoutMs = 15_000L) {
        val world = World3D(gravity = Vec3(0f, -9.81f, 0f))

        // Static large triangle covering XZ [-2, 4] x [-2, 4] at Y=0 to exercise all closestPointOnTriangle regions
        val triVerts = listOf(
            Vec3(0f, 0f, 0f),
            Vec3(4f, 0f, 0f),
            Vec3(0f, 0f, 4f)
        )
        val triBody = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.STATIC))
        triBody.attachCollider(ColliderDesc3D(shape = TriMeshShape3D(triVerts, intArrayOf(0, 1, 2))))

        // Drop spheres across vertex A, vertex B, vertex C, edge AB, edge BC, edge CA, and interior regions
        val probePoints = listOf(
            Vec3(-0.3f, 0.35f, -0.3f), // vertex A Voronoi
            Vec3(4.3f, 0.35f, -0.3f),  // vertex B Voronoi
            Vec3(-0.3f, 0.35f, 4.3f),  // vertex C Voronoi
            Vec3(1.5f, 0.35f, -0.3f),  // edge AB Voronoi
            Vec3(2.2f, 0.35f, 2.2f),   // edge BC Voronoi
            Vec3(-0.3f, 0.35f, 1.5f),  // edge CA Voronoi
            Vec3(1.0f, 0.35f, 1.0f)    // interior face
        )
        for ((i, p) in probePoints.withIndex()) {
            val sb = world.createRigidBody(
                RigidBodyDesc3D(
                    type = BodyType3D.DYNAMIC,
                    position = p,
                    linearVelocity = Vec3(0f, -2f, 0f)
                )
            )
            sb.attachCollider(ColliderDesc3D(shape = SphereShape3D(0.5f)))
            if (i == 0) {
                val cap = world.createRigidBody(
                    RigidBodyDesc3D(
                        type = BodyType3D.DYNAMIC,
                        position = Vec3(1f, 0.6f, 1f)
                    )
                )
                cap.attachCollider(ColliderDesc3D(shape = CapsuleShape3D(0.3f, 0.25f)))
            }
        }

        // Heightfield + ConvexHull + Cylinder colliders & joint + DebugRenderer wireframes
        val hf = HeightfieldShape3D(
            rows = 3,
            cols = 3,
            heights = floatArrayOf(0f, 0.2f, 0f, 0.2f, 0.5f, 0.2f, 0f, 0.2f, 0f),
            scale = Vec3(2f, 1f, 2f)
        )
        val hfBody = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.STATIC, position = Vec3(10f, 0f, 0f)))
        hfBody.attachCollider(ColliderDesc3D(shape = hf))

        val hullPts = listOf(
            Vec3(-0.5f, -0.5f, -0.5f), Vec3(0.5f, -0.5f, -0.5f),
            Vec3(0f, 0.5f, 0f), Vec3(0f, -0.5f, 0.5f)
        )
        val hullA = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.DYNAMIC, position = Vec3(10f, 1.2f, 0f)))
        hullA.attachCollider(ColliderDesc3D(shape = ConvexHullShape3D(hullPts)))

        val cylBody = world.createRigidBody(RigidBodyDesc3D(type = BodyType3D.DYNAMIC, position = Vec3(10f, 2.2f, 0f)))
        cylBody.attachCollider(ColliderDesc3D(shape = CylinderShape3D(0.5f, 0.4f)))

        // Default listener exercise + raycasts + mass/config edge paths
        val noopListener = DefaultNoOpCollisionListener3D()
        world.collisionListener = noopListener
        world.addJoint(FixedJoint3D(hullA, cylBody, Vec3(), Vec3(0f, -1f, 0f)))

        var drawnColliders = 0
        var drawnLines = 0
        val debugDraw = object : PhysicsDebugDraw3D {
            override var showColliders: Boolean = true
            override var showAABBs: Boolean = true
            override var showJoints: Boolean = true
            override var showContacts: Boolean = true

            override fun drawColliderShape(collider: Collider3D, worldTransform: Transform3D, color: RgbaColor) {
                drawnColliders++
            }

            override fun drawLine(start: Vec3, end: Vec3, color: RgbaColor) {
                drawnLines++
            }
        }
        world.step(1f / 60f)
        debugDraw.renderWorld(world)
        expect(drawnColliders > 0).toBe(true)
        expect(drawnLines > 0).toBe(true)

        val probeRay = Ray3D(Vec3(1f, 3f, 1f), Vec3(0f, -1f, 0f), 10f)
        expect(probeRay.pointAt(1f).y).toBeCloseTo(2f, 4)
        val rayHitTri = world.raycastClosest(probeRay)
        expect(rayHitTri).toBeNotNull()
        val rayHitHf = world.raycastClosest(Ray3D(Vec3(10f, 5f, 0f), Vec3(0f, -1f, 0f), 10f))
        expect(rayHitHf).toBeNotNull()

        // MassProperties3D zero & positive edge cases
        val zeroMass = MassProperties3D(mass = 0f, principalInertia = Vec3(0f, -1f, 2f))
        expect(zeroMass.invMass).toEqual(0f)
        expect(zeroMass.invPrincipalInertia.x).toEqual(0f)
        expect(zeroMass.invPrincipalInertia.y).toEqual(0f)
        expect(zeroMass.invPrincipalInertia.z).toBeCloseTo(0.5f, 4)

        // Box3DRuntimeConfig property parsing paths
        GenericUiExtensionRegistry.setExtensionProperty(Box3DRuntimeConfig.PROPERTY_ENABLE_VULKAN, "false")
        expect(Box3DRuntimeConfig.defaultEnableVulkan()).toBe(false)
        GenericUiExtensionRegistry.setExtensionProperty(Box3DRuntimeConfig.PROPERTY_ENABLE_VULKAN, "TRUE")
        expect(Box3DRuntimeConfig.defaultEnableVulkan()).toBe(true)
        GenericUiExtensionRegistry.setExtensionProperty(Box3DRuntimeConfig.PROPERTY_PREFER_GPU_PROCESS, "invalid")
        expect(Box3DRuntimeConfig.defaultPreferGpuProcess()).toBe(false)
        GenericUiExtensionRegistry.setExtensionProperty(Box3DRuntimeConfig.PROPERTY_PREFER_GPU_PROCESS, true)
        expect(Box3DRuntimeConfig.defaultPreferGpuProcess()).toBe(true)

        world.dispose()
    }
}

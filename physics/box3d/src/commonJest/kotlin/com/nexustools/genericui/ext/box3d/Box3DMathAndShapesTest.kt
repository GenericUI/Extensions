package com.nexustools.genericui.ext.box3d

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI

@JestSuite
val box3DMathAndShapesSuite: JestSuiteNode = jestSuite("Box3DMathAndShapesTest") {

    it("quat3DVec3Mat33Transform3DAndAABB3DOperationsAreExact") {
        val q = Quat3D().setFromAxisAngle(Vec3.UNIT_Y, (PI / 2.0).toFloat())
        val rotated = q.rotateVec3(Vec3.UNIT_X)
        expect(rotated.x).toBeCloseTo(0f, 4)
        expect(rotated.z).toBeCloseTo(-1f, 4)
        val unrotated = q.inverseRotateVec3(rotated)
        expect(unrotated.x).toBeCloseTo(1f, 4)
        expect(unrotated.z).toBeCloseTo(0f, 4)

        val qCombined = q * q.conjugate()
        expect(qCombined.w).toBeCloseTo(1f, 4)
        expect(qCombined.x).toBeCloseTo(0f, 4)

        val qZero = Quat3D(0f, 0f, 0f, 0f).normalize()
        expect(qZero).toEqual(Quat3D.IDENTITY)

        val qInt = Quat3D.IDENTITY.clone()
        qInt.integrateAngularVelocity(Vec3(0f, 2f, 0f), 0.1f)
        expect(qInt.y > 0f).toBe(true)
        qInt.copy(Quat3D.IDENTITY)
        expect(qInt).toEqual(Quat3D(0f, 0f, 0f, 1f))

        // Vec3
        val v = Vec3(3f, 4f, 0f)
        expect(v.lengthSq()).toBeCloseTo(25f, 4)
        expect(v.length()).toBeCloseTo(5f, 4)
        expect(v.distanceTo(Vec3(3f, 4f, 12f))).toBeCloseTo(12f, 4)
        expect((v / 0f)).toEqual(Vec3.ZERO)
        val negV = -v
        expect(negV.x).toBeCloseTo(-3f, 4)
        expect(negV.y).toBeCloseTo(-4f, 4)
        expect(negV.z).toBeCloseTo(0f, 4)
        expect((-Vec3(1f, 2f, 3f))).toEqual(Vec3(-1f, -2f, -3f))
        expect(Vec3.UNIT_X.cross(Vec3.UNIT_Y)).toEqual(Vec3.UNIT_Z)
        expect(Vec3.UNIT_X.dot(Vec3.UNIT_Y)).toEqual(0f)
        val vm = v.clone().addLocal(Vec3(1f, 1f, 1f)).subLocal(Vec3(1f, 1f, 1f)).mulLocal(2f)
        expect(vm).toEqual(Vec3(6f, 8f, 0f))
        expect(vm.normalized().length()).toBeCloseTo(1f, 4)

        // Mat33
        val m = Mat33.diagonal(2f, 3f, 4f)
        expect(m.mulVec(Vec3(1f, 2f, 3f))).toEqual(Vec3(2f, 6f, 12f))
        expect(m.clone().mulVec(Vec3(1f, 1f, 1f))).toEqual(Vec3(2f, 3f, 4f))

        // Transform3D
        val tf = Transform3D(Vec3(10f, 0f, 0f), q)
        val wp = tf.transformPoint(Vec3(1f, 2f, 0f))
        val lp = tf.inverseTransformPoint(wp)
        expect(lp.x).toBeCloseTo(1f, 4)
        expect(lp.y).toBeCloseTo(2f, 4)
        expect(lp.z).toBeCloseTo(0f, 4)
        tf.setIdentity()
        expect(tf.position).toEqual(Vec3.ZERO)

        // AABB3D
        val a = AABB3D(Vec3(0f, 0f, 0f), Vec3(2f, 4f, 6f))
        expect(a.center).toEqual(Vec3(1f, 2f, 3f))
        expect(a.extents).toEqual(Vec3(1f, 2f, 3f))
        expect(a.contains(Vec3(1f, 2f, 3f))).toBe(true)
        expect(a.contains(Vec3(5f, 2f, 3f))).toBe(false)
        expect(a.overlaps(AABB3D(Vec3(1f, 1f, 1f), Vec3(3f, 5f, 7f)))).toBe(true)
        expect(a.overlaps(AABB3D(Vec3(3f, 0f, 0f), Vec3(4f, 1f, 1f)))).toBe(false)
        expect(a.overlaps(AABB3D(Vec3(0f, 5f, 0f), Vec3(1f, 6f, 1f)))).toBe(false)
        expect(a.overlaps(AABB3D(Vec3(0f, 0f, 7f), Vec3(1f, 1f, 8f)))).toBe(false)
        val expanded = a.expandByScalar(1f)
        expect(expanded.min).toEqual(Vec3(-1f, -1f, -1f))
        expect(expanded.max).toEqual(Vec3(3f, 5f, 7f))
        val combined = a.combine(AABB3D(Vec3(-2f, 0f, 0f), Vec3(1f, 10f, 1f)))
        expect(combined.min).toEqual(Vec3(-2f, 0f, 0f))
        expect(combined.max).toEqual(Vec3(2f, 10f, 6f))
    }

    it("all7ColliderShapesComputeAABBsMassPropertiesAndSupportPoints") {
        val tf = Transform3D(Vec3(2f, 3f, 4f), Quat3D.IDENTITY)

        val box = BoxShape3D(1f, 2f, 3f)
        expect(box.computeAABB(tf)).toEqual(AABB3D(Vec3(1f, 1f, 1f), Vec3(3f, 5f, 7f)))
        expect(box.computeMassProperties(1f).mass).toBeCloseTo(48f, 3)
        expect(box.supportPoint(tf, Vec3(1f, 1f, 1f))).toEqual(Vec3(3f, 5f, 7f))

        val sphere = SphereShape3D(2f)
        expect(sphere.computeAABB(tf)).toEqual(AABB3D(Vec3(0f, 1f, 2f), Vec3(4f, 5f, 6f)))
        expect(sphere.computeMassProperties(1f).mass > 30f).toBe(true)
        expect(sphere.supportPoint(tf, Vec3(0f, 1f, 0f))).toEqual(Vec3(2f, 5f, 4f))

        val capsule = CapsuleShape3D(halfHeight = 1f, radius = 0.5f)
        expect(capsule.computeAABB(tf)).toEqual(AABB3D(Vec3(1.5f, 1.5f, 3.5f), Vec3(2.5f, 4.5f, 4.5f)))
        expect(capsule.computeMassProperties(1f).mass > 0f).toBe(true)
        expect(capsule.supportPoint(tf, Vec3(0f, 1f, 0f)).y).toBeCloseTo(4.5f, 4)

        val cylinder = CylinderShape3D(halfHeight = 2f, radius = 1f)
        expect(cylinder.computeAABB(tf)).toEqual(AABB3D(Vec3(1f, 1f, 3f), Vec3(3f, 5f, 5f)))
        expect(cylinder.computeMassProperties(1f).mass > 10f).toBe(true)
        expect(cylinder.supportPoint(tf, Vec3(1f, 1f, 0f))).toEqual(Vec3(3f, 5f, 4f))
        expect(cylinder.supportPoint(tf, Vec3(0f, -1f, 0f))).toEqual(Vec3(2f, 1f, 4f))

        val hull = ConvexHullShape3D(listOf(Vec3(-1f, -1f, -1f), Vec3(1f, 0f, 0f), Vec3(0f, 2f, 1f)))
        expect(hull.computeAABB(tf).max).toEqual(Vec3(3f, 5f, 5f))
        expect(hull.computeMassProperties(1f).mass > 0f).toBe(true)
        expect(hull.supportPoint(tf, Vec3(0f, 1f, 0f))).toEqual(Vec3(2f, 5f, 5f))
        val emptyHull = ConvexHullShape3D(emptyList())
        expect(emptyHull.computeAABB(tf)).toEqual(AABB3D(tf.position, tf.position))
        expect(emptyHull.supportPoint(tf, Vec3.UNIT_X)).toEqual(tf.position)

        val hf = HeightfieldShape3D(rows = 2, cols = 2, heights = floatArrayOf(0f, 2f, 1f, 3f), scale = Vec3(2f, 1f, 2f))
        expect(hf.heightAtGrid(1, 1)).toBeCloseTo(3f, 4)
        expect(hf.sampleHeightAtLocal(-1f, -1f)).toBeCloseTo(0f, 4)
        expect(hf.computeMassProperties(1f).mass).toEqual(0f)
        expect(hf.computeAABB(Transform3D()).max.y).toBeCloseTo(3f, 4)
        expect(hf.supportPoint(Transform3D(), Vec3(1f, 1f, 1f)).y).toBeCloseTo(3f, 4)

        val mesh = TriMeshShape3D(
            vertices = listOf(Vec3(-1f, 0f, -1f), Vec3(1f, 0f, -1f), Vec3(0f, 0f, 1f)),
            indices = intArrayOf(0, 1, 2)
        )
        expect(mesh.computeMassProperties(1f).mass).toEqual(0f)
        expect(mesh.computeAABB(tf).min).toEqual(Vec3(1f, 3f, 3f))
        expect(mesh.supportPoint(tf, Vec3(0f, 0f, 1f))).toEqual(Vec3(2f, 3f, 5f))
        expect(TriMeshShape3D(emptyList(), intArrayOf()).supportPoint(tf, Vec3.UNIT_X)).toEqual(tf.position)
    }
}

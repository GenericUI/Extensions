package com.nexustools.genericui.ext.threejs

import com.nexustools.genericui.ext.threejs.math.Box2
import com.nexustools.genericui.ext.threejs.math.Box3
import com.nexustools.genericui.ext.threejs.math.Color
import com.nexustools.genericui.ext.threejs.math.Euler
import com.nexustools.genericui.ext.threejs.math.Frustum
import com.nexustools.genericui.ext.threejs.math.MathUtils
import com.nexustools.genericui.ext.threejs.math.Matrix3
import com.nexustools.genericui.ext.threejs.math.Matrix4
import com.nexustools.genericui.ext.threejs.math.Plane
import com.nexustools.genericui.ext.threejs.math.Quaternion
import com.nexustools.genericui.ext.threejs.math.Ray
import com.nexustools.genericui.ext.threejs.math.Sphere
import com.nexustools.genericui.ext.threejs.math.Vector2
import com.nexustools.genericui.ext.threejs.math.Vector3
import com.nexustools.genericui.ext.threejs.math.Vector4
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.abs

private fun approx(a: Float, b: Float, eps: Float = 1e-3f): Boolean = abs(a - b) <= eps

@JestSuite
val threeJsMathSuite: JestSuiteNode = jestSuite("ThreeJsMathTest") {

    it("exercisesMathUtilsAndColor") {
        val uuid = MathUtils.generateUUID()
        expect(uuid.length).toEqual(36)
        expect(uuid[14]).toEqual('4')
        expect(MathUtils.nextObjectId() < MathUtils.nextObjectId()).toBe(true)

        expect(MathUtils.clamp(5f, 0f, 3f)).toEqual(3f)
        expect(MathUtils.euclideanModulo(-1f, 4f)).toEqual(3f)
        expect(MathUtils.mapLinear(5f, 0f, 10f, 100f, 200f)).toEqual(150f)
        expect(MathUtils.inverseLerp(10f, 20f, 15f)).toEqual(0.5f)
        expect(MathUtils.inverseLerp(10f, 10f, 15f)).toEqual(0f)
        expect(MathUtils.lerp(0f, 10f, 0.25f)).toEqual(2.5f)
        expect(MathUtils.damp(0f, 10f, 5f, 0.1f) > 0f).toBe(true)
        expect(MathUtils.smoothstep(0f, 1f, 2f)).toEqual(0f)
        expect(MathUtils.smoothstep(3f, 1f, 2f)).toEqual(1f)
        expect(MathUtils.smoothstep(1.5f, 1f, 2f)).toEqual(0.5f)
        expect(MathUtils.smootherstep(0f, 1f, 2f)).toEqual(0f)
        expect(MathUtils.smootherstep(3f, 1f, 2f)).toEqual(1f)
        expect(MathUtils.smootherstep(1.5f, 1f, 2f)).toEqual(0.5f)
        expect(approx(MathUtils.degToRad(180f), PI.toFloat())).toBe(true)
        expect(approx(MathUtils.radToDeg(PI.toFloat()), 180f)).toBe(true)
        expect(MathUtils.isPowerOfTwo(16)).toBe(true)
        expect(MathUtils.isPowerOfTwo(18)).toBe(false)
        expect(MathUtils.isPowerOfTwo(0)).toBe(false)
        expect(MathUtils.ceilPowerOfTwo(5f)).toEqual(8)
        expect(MathUtils.floorPowerOfTwo(5f)).toEqual(4)

        val cHex = Color(0x336699)
        expect(cHex.getHex()).toEqual(0x336699)
        val cStr = Color("#ff8000")
        expect(approx(cStr.r, 1f)).toBe(true)
        val cCopy = cStr.clone().copy(cHex).multiplyScalar(0.5f).lerp(Color(0xffffff), 0.5f)
        val rgba = cCopy.toRgbaColor(0.5f)
        expect(rgba.a in 126..129).toBe(true)
    }

    it("exercisesVector2Vector3Vector4") {
        val v2 = Vector2(3f, 4f)
        expect(approx(v2.length(), 5f)).toBe(true)
        expect(v2.clone().normalize().let { approx(it.length(), 1f) }).toBe(true)
        expect(Vector2().normalize()).toEqual(Vector2(0f, 0f))
        expect(Vector2(1f, 0f).dot(Vector2(0f, 1f))).toEqual(0f)
        expect(Vector2(1f, 0f).cross(Vector2(0f, 1f))).toEqual(1f)
        expect(approx(Vector2(1f, 0f).distanceTo(Vector2(4f, 4f)), 5f)).toBe(true)
        val rotV2 = Vector2(1f, 0f).rotateAround(Vector2(0f, 0f), (PI / 2.0).toFloat())
        expect(approx(rotV2.x, 0f) && approx(rotV2.y, 1f)).toBe(true)
        val lerped2 = Vector2(0f, 0f).lerp(Vector2(10f, 20f), 0.5f)
        expect(lerped2).toEqual(Vector2(5f, 10f))
        expect(Vector2(2f, 3f).add(Vector2(1f, 1f)).sub(Vector2(1f, 2f)).divideScalar(2f)).toEqual(Vector2(1f, 1f))
        expect(Vector2(2f, 3f).divideScalar(0f)).toEqual(Vector2(0f, 0f))
        expect(Vector2(1f, 0f).angle() >= 0f).toBe(true)
        expect(Vector2().setScalar(3f).addVectors(Vector2(1f, 2f), Vector2(3f, 4f)).subVectors(Vector2(5f, 5f), Vector2(1f, 2f))).toEqual(Vector2(4f, 3f))

        val v3 = Vector3(1f, 2f, 3f)
        expect(v3.clone().addScalar(1f).sub(Vector3(1f, 1f, 1f))).toEqual(v3)
        expect(Vector3(1f, 2f, 3f).multiply(Vector3(2f, 3f, 4f)).divideScalar(2f)).toEqual(Vector3(1f, 3f, 6f))
        expect(Vector3(1f, 2f, 3f).divideScalar(0f)).toEqual(Vector3(0f, 0f, 0f))
        expect(Vector3(1f, 5f, 2f).min(Vector3(3f, 2f, 4f)).max(Vector3(2f, 1f, 3f))).toEqual(Vector3(2f, 2f, 3f))
        expect(Vector3(-5f, 5f, 15f).clamp(Vector3(0f, 0f, 0f), Vector3(10f, 10f, 10f))).toEqual(Vector3(0f, 5f, 10f))
        expect(Vector3(1f, -2f, 3f).negate()).toEqual(Vector3(-1f, 2f, -3f))
        expect(approx(Vector3(3f, 0f, 0f).setLength(5f).length(), 5f)).toBe(true)
        expect(Vector3().lerpVectors(Vector3(0f, 0f, 0f), Vector3(10f, 20f, 30f), 0.5f)).toEqual(Vector3(5f, 10f, 15f))
        expect(Vector3(1f, 0f, 0f).cross(Vector3(0f, 1f, 0f))).toEqual(Vector3(0f, 0f, 1f))
        expect(approx(Vector3(1f, 0f, 0f).angleTo(Vector3(0f, 1f, 0f)), (PI / 2.0).toFloat())).toBe(true)
        expect(approx(Vector3(0f, 0f, 0f).angleTo(Vector3(1f, 0f, 0f)), (PI / 2.0).toFloat())).toBe(true)

        val m3 = Matrix3().set(2f, 0f, 0f, 0f, 3f, 0f, 0f, 0f, 4f)
        expect(Vector3(1f, 1f, 1f).applyMatrix3(m3)).toEqual(Vector3(2f, 3f, 4f))
        val m4 = Matrix4().makeTranslation(5f, 6f, 7f)
        expect(Vector3(1f, 2f, 3f).applyMatrix4(m4)).toEqual(Vector3(6f, 8f, 10f))
        expect(Vector3().setFromMatrixPosition(m4)).toEqual(Vector3(5f, 6f, 7f))

        val v4 = Vector4(1f, 2f, 3f, 1f)
        expect(v4.clone().add(Vector4(1f, 1f, 1f, 1f)).sub(Vector4(1f, 1f, 1f, 1f))).toEqual(v4)
        expect(Vector4(0f, 0f, 0f, 0f).normalize()).toEqual(Vector4(0f, 0f, 0f, 1f))
        expect(approx(Vector4(3f, 4f, 0f, 0f).normalize().length(), 1f)).toBe(true)
        expect(v4.clone().applyMatrix4(m4)).toEqual(Vector4(6f, 8f, 10f, 1f))
    }

    it("exercisesQuaternionEulerMatrix3AndMatrix4") {
        val eXyz = Euler(0.3f, 0.4f, 0.5f, "XYZ")
        val eYxz = Euler(0.2f, 0.3f, 0.4f, "YXZ")
        val eZxy = Euler(0.1f, 0.2f, 0.3f, "ZXY")
        val q1 = Quaternion().setFromEuler(eXyz)
        val q2 = Quaternion().setFromEuler(eYxz)
        val q3 = Quaternion().setFromEuler(eZxy)
        expect(approx(q1.length(), 1f)).toBe(true)
        expect(approx(q2.length(), 1f)).toBe(true)
        expect(approx(q3.length(), 1f)).toBe(true)

        // All 4 branches of setFromRotationMatrix
        val mRotX = Matrix4().makeRotationX(PI.toFloat())
        val mRotY = Matrix4().makeRotationY(PI.toFloat())
        val mRotZ = Matrix4().makeRotationZ(PI.toFloat())
        val mIdent = Matrix4().identity()
        expect(approx(Quaternion().setFromRotationMatrix(mRotX).length(), 1f)).toBe(true)
        expect(approx(Quaternion().setFromRotationMatrix(mRotY).length(), 1f)).toBe(true)
        expect(approx(Quaternion().setFromRotationMatrix(mRotZ).length(), 1f)).toBe(true)
        expect(approx(Quaternion().setFromRotationMatrix(mIdent).w, 1f)).toBe(true)

        // Slerp edge cases: t=0, t=1, opposite hemisphere dot<0, identical, normal
        val qAxis = Quaternion().setFromAxisAngle(Vector3(0f, 1f, 0f), (PI / 2.0).toFloat())
        val qNeg = Quaternion(-qAxis.x, -qAxis.y, -qAxis.z, -qAxis.w)
        expect(qAxis.clone().slerp(qNeg, 0f)).toEqual(qAxis)
        expect(qAxis.clone().slerp(qNeg, 1f)).toEqual(qNeg)
        expect(approx(qAxis.clone().slerp(qNeg, 0.5f).length(), 1f)).toBe(true)
        expect(approx(Quaternion().slerp(qAxis, 0.5f).length(), 1f)).toBe(true)
        expect(Quaternion(0f, 0f, 0f, 0f).normalize()).toEqual(Quaternion(0f, 0f, 0f, 1f))

        val qInv = qAxis.clone().invert()
        val prod = qAxis.clone().multiply(qInv)
        expect(approx(prod.w, 1f) && approx(prod.x, 0f)).toBe(true)
        val pre = qAxis.clone().premultiply(qInv)
        expect(approx(pre.w, 1f)).toBe(true)

        // Euler gimbal lock branch & normal branch
        val eulerFromRot = Euler().setFromRotationMatrix(Matrix4().makeRotationY((PI / 2.0).toFloat()))
        expect(approx(eulerFromRot.y, (PI / 2.0).toFloat())).toBe(true)
        val eulerNormal = Euler().setFromQuaternion(qAxis)
        expect(approx(eulerNormal.y, (PI / 2.0).toFloat())).toBe(true)

        // Matrix3 invert (normal + singular) & getNormalMatrix
        val m4 = Matrix4().compose(Vector3(1f, 2f, 3f), qAxis, Vector3(2f, 3f, 4f))
        val normMat = Matrix3().getNormalMatrix(m4)
        expect(normMat.determinant() != 0f).toBe(true)
        val singular3 = Matrix3().set(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f).invert()
        expect(singular3.elements.all { it == 0f }).toBe(true)

        // Matrix4 compose/decompose (including negative scale determinant < 0), invert, transpose, lookAt
        val outPos = Vector3()
        val outQuat = Quaternion()
        val outScale = Vector3()
        m4.decompose(outPos, outQuat, outScale)
        expect(outPos).toEqual(Vector3(1f, 2f, 3f))
        expect(approx(outScale.x, 2f) && approx(outScale.y, 3f) && approx(outScale.z, 4f)).toBe(true)

        val negMat = Matrix4().makeScale(-2f, 2f, 2f)
        negMat.decompose(outPos, outQuat, outScale)
        expect(approx(outScale.x, -2f)).toBe(true)

        val m4Inv = m4.clone().invert()
        val identCheck = m4.clone().multiply(m4Inv)
        expect(approx(identCheck.elements[0], 1f) && approx(identCheck.elements[12], 0f)).toBe(true)
        val singular4 = Matrix4().makeScale(0f, 0f, 0f).invert()
        expect(singular4.elements.all { it == 0f }).toBe(true)
        expect(approx(m4.getMaxScaleOnAxis(), 4f)).toBe(true)
        expect(m4.clone().transpose().elements[3]).toEqual(m4.elements[12])
        expect(Matrix4().premultiply(m4).elements[12]).toEqual(m4.elements[12])

        // LookAt edge cases (eye == target and eye parallel to up)
        val lookZero = Matrix4().lookAt(Vector3(0f, 0f, 0f), Vector3(0f, 0f, 0f), Vector3(0f, 1f, 0f))
        expect(approx(lookZero.determinant(), 1f)).toBe(true)
        val lookUp = Matrix4().lookAt(Vector3(0f, 5f, 0f), Vector3(0f, 0f, 0f), Vector3(0f, 1f, 0f))
        expect(approx(lookUp.determinant(), 1f)).toBe(true)
    }

    it("exercisesBox2Box3SpherePlaneRayAndFrustum") {
        val b2 = Box2()
        expect(b2.isEmpty()).toBe(true)
        expect(b2.getCenter()).toEqual(Vector2(0f, 0f))
        expect(b2.getSize()).toEqual(Vector2(0f, 0f))
        b2.expandByPoint(Vector2(0f, 0f)).expandByPoint(Vector2(4f, 6f))
        expect(b2.isEmpty()).toBe(false)
        expect(b2.getCenter()).toEqual(Vector2(2f, 3f))
        expect(b2.getSize()).toEqual(Vector2(4f, 6f))
        expect(b2.containsPoint(Vector2(2f, 3f))).toBe(true)
        expect(b2.containsPoint(Vector2(5f, 3f))).toBe(false)
        expect(b2.intersectsBox(Box2(Vector2(3f, 5f), Vector2(6f, 7f)))).toBe(true)
        expect(b2.makeEmpty().isEmpty()).toBe(true)

        val b3 = Box3()
        expect(b3.isEmpty()).toBe(true)
        expect(b3.getCenter()).toEqual(Vector3())
        expect(b3.getSize()).toEqual(Vector3())
        b3.expandByPoint(Vector3(-1f, -2f, -3f)).expandByPoint(Vector3(1f, 2f, 3f)).expandByScalar(1f)
        expect(b3.containsPoint(Vector3(0f, 0f, 0f))).toBe(true)
        expect(b3.intersectsBox(Box3(Vector3(1f, 1f, 1f), Vector3(5f, 5f, 5f)))).toBe(true)
        b3.union(Box3(Vector3(-5f, 0f, 0f), Vector3(0f, 0f, 0f)))
        expect(b3.min.x).toEqual(-5f)
        b3.applyMatrix4(Matrix4().makeTranslation(10f, 0f, 0f))
        expect(b3.min.x).toEqual(5f)
        expect(b3.clone().makeEmpty().isEmpty()).toBe(true)

        val sph = Sphere(Vector3(0f, 0f, 0f), 2f)
        expect(sph.isEmpty()).toBe(false)
        expect(sph.containsPoint(Vector3(1f, 0f, 0f))).toBe(true)
        expect(sph.distanceToPoint(Vector3(5f, 0f, 0f))).toEqual(3f)
        expect(sph.intersectsSphere(Sphere(Vector3(3f, 0f, 0f), 1.5f))).toBe(true)
        expect(sph.intersectsBox(Box3(Vector3(1f, 1f, 1f), Vector3(3f, 3f, 3f)))).toBe(true)
        sph.applyMatrix4(Matrix4().makeTranslation(2f, 0f, 0f))
        expect(sph.center.x).toEqual(2f)
        expect(sph.clone().makeEmpty().isEmpty()).toBe(true)

        val plane = Plane().setFromNormalAndCoplanarPoint(Vector3(0f, 2f, 0f), Vector3(0f, 3f, 0f)).normalize()
        expect(approx(plane.distanceToPoint(Vector3(0f, 5f, 0f)), 2f)).toBe(true)
        expect(approx(plane.distanceToSphere(Sphere(Vector3(0f, 5f, 0f), 1f)), 1f)).toBe(true)
        expect(plane.projectPoint(Vector3(4f, 10f, 2f))).toEqual(Vector3(4f, 3f, 2f))

        val ray = Ray(Vector3(0f, 0f, 5f), Vector3(0f, 0f, -1f))
        expect(ray.intersectSphere(Sphere(Vector3(0f, 0f, 0f), 1f))).toEqual(Vector3(0f, 0f, 1f))
        expect(ray.intersectSphere(Sphere(Vector3(10f, 0f, 0f), 1f))).toBeNull()
        expect(ray.intersectPlane(Plane(Vector3(0f, 0f, 1f), 0f))).toEqual(Vector3(0f, 0f, 0f))
        expect(Ray(Vector3(0f, 0f, 0f), Vector3(1f, 0f, 0f)).intersectPlane(Plane(Vector3(0f, 1f, 0f), 0f))).toEqual(Vector3(0f, 0f, 0f))
        expect(Ray(Vector3(0f, 1f, 0f), Vector3(1f, 0f, 0f)).intersectPlane(Plane(Vector3(0f, 1f, 0f), 0f))).toBeNull()
        expect(ray.intersectBox(Box3(Vector3(-1f, -1f, -1f), Vector3(1f, 1f, 1f)))).toEqual(Vector3(0f, 0f, 1f))
        expect(ray.intersectBox(Box3(Vector3(5f, 5f, -1f), Vector3(6f, 6f, 1f)))).toBeNull()

        val triHit = ray.intersectTriangle(Vector3(-1f, -1f, 0f), Vector3(1f, -1f, 0f), Vector3(0f, 1f, 0f), backfaceCulling = false)
        expect(triHit).toEqual(Vector3(0f, 0f, 0f))
        // Backface culled when winding faces away from ray
        expect(ray.intersectTriangle(Vector3(-1f, -1f, 0f), Vector3(0f, 1f, 0f), Vector3(1f, -1f, 0f), backfaceCulling = true)).toBeNull()

        val proj = Matrix4().makePerspectiveFov(60f, 1f, 1f, 100f)
        val frustum = Frustum().setFromProjectionMatrix(proj)
        expect(frustum.containsPoint(Vector3(0f, 0f, -10f))).toBe(true)
        expect(frustum.containsPoint(Vector3(0f, 0f, 5f))).toBe(false)
        expect(frustum.intersectsSphere(Sphere(Vector3(0f, 0f, -10f), 1f))).toBe(true)
        expect(frustum.intersectsBox(Box3(Vector3(-1f, -1f, -12f), Vector3(1f, 1f, -8f)))).toBe(true)
        expect(frustum.intersectsBox(Box3(Vector3(100f, 100f, -10f), Vector3(101f, 101f, -9f)))).toBe(false)
    }
}

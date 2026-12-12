package com.nexustools.genericui.ext.engine.math

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI

@JestSuite
val engineMathTypesSuite: JestSuiteNode = jestSuite("EngineMathTypesTest") {

    it("vec2fAndVec3fCoverAllArithmeticRotationLerpAndZeroNormalization") {
        val v2 = Vec2f(3f, 4f)
        expect(v2.lengthSquared()).toBeCloseTo(25f, 4)
        expect(v2.length()).toBeCloseTo(5f, 4)
        expect(v2.distanceTo(Vec2f(0f, 0f))).toBeCloseTo(5f, 4)
        expect((v2 + Vec2f(1f, -1f))).toEqual(Vec2f(4f, 3f))
        expect((v2 - Vec2f(1f, 2f))).toEqual(Vec2f(2f, 2f))
        expect((v2 * 2f)).toEqual(Vec2f(6f, 8f))
        expect((v2 / 2f)).toEqual(Vec2f(1.5f, 2f))
        expect((v2 / 0f)).toEqual(Vec2f.ZERO)
        expect((-v2)).toEqual(Vec2f(-3f, -4f))
        expect(v2.dot(Vec2f(1f, 2f))).toBeCloseTo(11f, 4)
        expect(v2.cross(Vec2f(1f, 2f))).toBeCloseTo(2f, 4)
        expect(v2.normalized().length()).toBeCloseTo(1f, 4)
        expect(Vec2f.ZERO.normalized()).toEqual(Vec2f.ZERO)
        expect(Vec2f.ZERO.copy().normalizeLocal()).toEqual(Vec2f.ZERO)

        val rot90 = Vec2f.UNIT_X.rotatedBy((PI / 2.0).toFloat())
        expect(rot90.x).toBeCloseTo(0f, 4)
        expect(rot90.y).toBeCloseTo(1f, 4)
        expect(rot90.angleRad()).toBeCloseTo((PI / 2.0).toFloat(), 4)
        expect(Vec2f.fromAngle(0f, 3f)).toEqual(Vec2f(3f, 0f))
        expect(Vec2f.ZERO.lerp(Vec2f.ONE, 0.25f)).toEqual(Vec2f(0.25f, 0.25f))

        val mut2 = Vec2f().copyFrom(v2)
        expect(mut2.normalizeLocal().length()).toBeCloseTo(1f, 4)

        val v3 = Vec3f(1f, 2f, 2f)
        expect(v3.lengthSquared()).toBeCloseTo(9f, 4)
        expect(v3.length()).toBeCloseTo(3f, 4)
        expect(v3.distanceTo(Vec3f(1f, 2f, 5f))).toBeCloseTo(3f, 4)
        expect((v3 + Vec3f(1f, 0f, 1f))).toEqual(Vec3f(2f, 2f, 3f))
        expect((v3 - Vec3f(1f, 1f, 1f))).toEqual(Vec3f(0f, 1f, 1f))
        expect((v3 * 3f)).toEqual(Vec3f(3f, 6f, 6f))
        expect((v3 / 2f)).toEqual(Vec3f(0.5f, 1f, 1f))
        expect((v3 / 0f)).toEqual(Vec3f.ZERO)
        expect((-v3)).toEqual(Vec3f(-1f, -2f, -2f))
        expect(Vec3f.UNIT_X.cross(Vec3f.UNIT_Y)).toEqual(Vec3f.UNIT_Z)
        expect(Vec3f.UNIT_X.dot(Vec3f.UNIT_Z)).toEqual(0f)
        expect(Vec3f.ZERO.normalized()).toEqual(Vec3f.ZERO)
        expect(Vec3f.ZERO.copy().normalizeLocal()).toEqual(Vec3f.ZERO)
        expect(Vec3f.ZERO.lerp(Vec3f.ONE, 0.5f)).toEqual(Vec3f(0.5f, 0.5f, 0.5f))
        val mut3 = Vec3f().copyFrom(v3).normalizeLocal()
        expect(mut3.length()).toBeCloseTo(1f, 4)
    }

    it("quat4fMat4fAffineMatrix2DAndSpatialTransformCoverRoundTripsAndSingularCases") {
        val qx = Quat4f.fromAxisAngle(Vec3f.UNIT_X, (PI / 2.0).toFloat())
        val rotatedY = qx.rotateVec(Vec3f.UNIT_Y)
        expect(rotatedY.y).toBeCloseTo(0f, 4)
        expect(rotatedY.z).toBeCloseTo(1f, 4)

        val qInv = qx.inverted()
        val back = (qx * qInv)
        expect(back.w).toBeCloseTo(1f, 4)
        expect(Quat4f(0f, 0f, 0f, 0f).normalized()).toEqual(Quat4f.IDENTITY)
        expect(Quat4f(0f, 0f, 0f, 0f).inverted()).toEqual(Quat4f.IDENTITY)
        expect(Quat4f(0f, 0f, 0f, 0f).normalizeLocal()).toEqual(Quat4f.IDENTITY)

        // Slerp short path & antipodal flip
        val qNeg = Quat4f(-qx.x, -qx.y, -qx.z, -qx.w)
        val slerpedClose = qx.slerp(qNeg, 0.5f)
        expect(slerpedClose.length()).toBeCloseTo(1f, 4)
        val slerpedMid = Quat4f.IDENTITY.slerp(qx, 0.5f)
        expect(slerpedMid.length()).toBeCloseTo(1f, 4)

        // Euler roundtrip & gimbal lock branch
        val qEuler = Quat4f.fromEulerRadians(0.2f, 0.3f, -0.4f)
        val euler = qEuler.toEulerRadians()
        expect(euler.x).toBeCloseTo(0.2f, 3)
        expect(euler.y).toBeCloseTo(0.3f, 3)
        expect(euler.z).toBeCloseTo(-0.4f, 3)
        val gimbal = Quat4f.fromAxisAngle(Vec3f.UNIT_Y, (PI / 2.0).toFloat()).toEulerRadians()
        expect(gimbal.y).toBeCloseTo((PI / 2.0).toFloat(), 3)

        // Mat4f
        expect { Mat4f(FloatArray(4)) }.toThrow("Mat4f requires exactly 16 elements")
        val composed = Mat4f.compose(
            Vec3f(10f, 20f, 30f),
            Quat4f.fromAxisAngle(Vec3f.UNIT_Z, (PI / 2.0).toFloat()),
            Vec3f(2f, 2f, 2f)
        )
        val tp = composed.transformPoint(Vec3f(1f, 0f, 0f))
        expect(tp.x).toBeCloseTo(10f, 4)
        expect(tp.y).toBeCloseTo(22f, 4)
        expect(tp.z).toBeCloseTo(30f, 4)

        val invMat = composed.inverted()!!
        val roundTrip = composed * invMat
        expect(roundTrip.elements[0]).toBeCloseTo(1f, 4)
        expect(roundTrip.elements[5]).toBeCloseTo(1f, 4)
        expect(roundTrip.elements[10]).toBeCloseTo(1f, 4)
        expect(roundTrip.elements[12]).toBeCloseTo(0f, 4)

        val singularMat = Mat4f(FloatArray(16) { 0f })
        expect(singularMat.inverted()).toBeNull()

        val persp = Mat4f.perspectiveFov(60f, 16f / 9f, 0.1f, 100f)
        expect(persp.elements[11]).toBeCloseTo(-1f, 4)
        val view = Mat4f.lookAt(Vec3f(0f, 0f, 5f), Vec3f.ZERO)
        expect(view.transformPoint(Vec3f(0f, 0f, 0f)).z).toBeCloseTo(-5f, 4)
        expect(Mat4f.translation(1f, 2f, 3f).transformDirection(Vec3f(1f, 0f, 0f))).toEqual(Vec3f(1f, 0f, 0f))
        expect(Mat4f.scale(2f, 3f, 4f).transformPoint(Vec3f(1f, 1f, 1f))).toEqual(Vec3f(2f, 3f, 4f))

        // AffineMatrix2D
        val aff = AffineMatrix2D.fromTRS(x = 5f, y = 10f, rotationRad = (PI / 2.0).toFloat(), scaleX = 2f, scaleY = 3f)
        val ap = aff.transformPoint(Vec2f(1f, 0f))
        expect(ap.x).toBeCloseTo(5f, 4)
        expect(ap.y).toBeCloseTo(12f, 4)
        val affInv = aff.inverted()!!
        expect(affInv.transformPoint(ap).x).toBeCloseTo(1f, 4)
        expect(affInv.transformPoint(ap).y).toBeCloseTo(0f, 4)
        expect(AffineMatrix2D(0f, 0f, 0f, 0f, 0f, 0f).inverted()).toBeNull()

        // SpatialTransform
        val st = SpatialTransform()
            .setPosition2D(4f, 5f)
            .translate2D(1f, 2f)
            .translate(0f, 0f, 3f)
            .setRotation2D(0.5f)
            .setScale2D(2f, 3f)
        expect(st.position2D).toEqual(Vec2f(5f, 7f))
        expect(st.rotation2DRad).toBeCloseTo(0.5f, 4)
        expect(st.scale2D).toEqual(Vec2f(2f, 3f))
        st.eulerAnglesRad = Vec3f(0.1f, 0.2f, 0.3f)
        expect(st.toLocalMatrix4().transformPoint(Vec3f.ZERO)).toEqual(Vec3f(5f, 7f, 3f))
        expect(st.toLocalAffine2D().transformPoint(Vec2f.ZERO)).toEqual(Vec2f(5f, 7f))
    }
}

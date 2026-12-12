package com.nexustools.genericui.ext.box2d

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.abs

@JestSuite
val box2DShapesAndMathSuite: JestSuiteNode = jestSuite("Box2DShapesAndMathTest") {

    it("vec2OperationsNormalizeDotCrossAndDistanceAreAccurate") {
        val v = Vec2(3f, 4f)
        expect(v.lengthSquared()).toBeCloseTo(25f, 4)
        expect(v.length()).toBeCloseTo(5f, 4)

        val cloned = v.clone()
        expect(cloned).toEqual(Vec2(3f, 4f))
        expect(cloned.normalize()).toBeCloseTo(5f, 4)
        expect(cloned.x).toBeCloseTo(0.6f, 4)
        expect(cloned.y).toBeCloseTo(0.8f, 4)

        val tiny = Vec2(1e-9f, 0f)
        expect(tiny.normalize()).toEqual(0f)

        val a = Vec2(1f, 2f)
        val b = Vec2(4f, -3f)
        expect(a + b).toEqual(Vec2(5f, -1f))
        expect(a - b).toEqual(Vec2(-3f, 5f))
        expect(a * 2f).toEqual(Vec2(2f, 4f))
        expect(-a).toEqual(Vec2(-1f, -2f))
        expect(a.dot(b)).toBeCloseTo(-2f, 4)
        expect(a.cross(b)).toBeCloseTo(-11f, 4)
        expect(Vec2.dot(a, b)).toBeCloseTo(-2f, 4)
        expect(Vec2.cross(a, b)).toBeCloseTo(-11f, 4)
        expect(Vec2.cross(a, 2f)).toEqual(Vec2(4f, -2f))
        expect(Vec2.cross(2f, a)).toEqual(Vec2(-4f, 2f))
        expect(Vec2.distanceSquared(Vec2(1f, 1f), Vec2(4f, 5f))).toBeCloseTo(25f, 4)
        expect(Vec2.distance(Vec2(1f, 1f), Vec2(4f, 5f))).toBeCloseTo(5f, 4)

        val mut = Vec2(1f, 1f)
        mut.addLocal(Vec2(2f, 3f))
        expect(mut).toEqual(Vec2(3f, 4f))
        mut.addScaledLocal(Vec2(1f, -2f), 2f)
        expect(mut).toEqual(Vec2(5f, 0f))
        mut.subLocal(Vec2(1f, 2f))
        expect(mut).toEqual(Vec2(4f, -2f))
        mut.mulLocal(0.5f)
        expect(mut).toEqual(Vec2(2f, -1f))
        mut.copy(Vec2(7f, 8f))
        expect(mut).toEqual(Vec2(7f, 8f))
        mut.setZero()
        expect(mut).toEqual(Vec2(0f, 0f))
    }

    it("rotTransform2DAndMat22HandleRotationsInversesAndSingularMatrices") {
        val quarterTurn = (PI / 2.0).toFloat()
        val rot = Rot(quarterTurn)
        expect(rot.getAngle()).toBeCloseTo(quarterTurn, 4)
        expect(rot.getXAxis().x).toBeCloseTo(0f, 4)
        expect(rot.getXAxis().y).toBeCloseTo(1f, 4)
        expect(rot.getYAxis().x).toBeCloseTo(-1f, 4)
        expect(rot.getYAxis().y).toBeCloseTo(0f, 4)

        val rotated = rot.mulVec(Vec2(1f, 0f))
        expect(rotated.x).toBeCloseTo(0f, 4)
        expect(rotated.y).toBeCloseTo(1f, 4)
        val unrotated = rot.mulTransVec(rotated)
        expect(unrotated.x).toBeCloseTo(1f, 4)
        expect(unrotated.y).toBeCloseTo(0f, 4)

        rot.setIdentity()
        expect(rot.getAngle()).toBeCloseTo(0f, 5)
        rot.set(quarterTurn)
        expect(rot.getAngle()).toBeCloseTo(quarterTurn, 4)

        val xf = Transform2D()
        xf.set(Vec2(10f, 20f), quarterTurn)
        val worldPt = xf.mul(Vec2(2f, 0f))
        expect(worldPt.x).toBeCloseTo(10f, 4)
        expect(worldPt.y).toBeCloseTo(22f, 4)
        val localPt = xf.mulTrans(worldPt)
        expect(localPt.x).toBeCloseTo(2f, 4)
        expect(localPt.y).toBeCloseTo(0f, 4)
        xf.setIdentity()
        expect(xf.p).toEqual(Vec2(0f, 0f))
        expect(xf.q.getAngle()).toBeCloseTo(0f, 5)

        val m = Mat22(Vec2(2f, 1f), Vec2(1f, 3f))
        val rhs = Vec2(5f, 5f)
        val sol = m.solve(rhs)
        val check = m.mul(sol)
        expect(check.x).toBeCloseTo(rhs.x, 4)
        expect(check.y).toBeCloseTo(rhs.y, 4)

        val inv = m.getInverse()
        val id = m.mul(inv.ex)
        expect(id.x).toBeCloseTo(1f, 4)
        expect(id.y).toBeCloseTo(0f, 4)

        val singular = Mat22(Vec2(1f, 2f), Vec2(2f, 4f))
        expect(singular.getInverse()).toEqual(Mat22(Vec2(0f, 0f), Vec2(0f, 0f)))
        expect(singular.solve(Vec2(1f, 1f))).toEqual(Vec2(0f, 0f))

        m.setZero()
        expect(m).toEqual(Mat22(Vec2(0f, 0f), Vec2(0f, 0f)))
        m.setIdentity()
        expect(m).toEqual(Mat22(Vec2(1f, 0f), Vec2(0f, 1f)))
    }

    it("aabb2DValidatesBoundsExtentsPerimeterCombineContainsAndOverlaps") {
        val boxA = AABB2D(Vec2(0f, 0f), Vec2(4f, 6f))
        expect(boxA.isValid()).toBe(true)
        expect(boxA.getCenter()).toEqual(Vec2(2f, 3f))
        expect(boxA.getExtents()).toEqual(Vec2(2f, 3f))
        expect(boxA.getPerimeter()).toBeCloseTo(20f, 4)

        val inner = AABB2D(Vec2(1f, 1f), Vec2(3f, 4f))
        expect(boxA.contains(inner)).toBe(true)
        expect(inner.contains(boxA)).toBe(false)
        expect(boxA.overlaps(inner)).toBe(true)

        val disjointRight = AABB2D(Vec2(5f, 0f), Vec2(6f, 2f))
        val disjointLeft = AABB2D(Vec2(-3f, 0f), Vec2(-1f, 2f))
        val disjointTop = AABB2D(Vec2(0f, 7f), Vec2(2f, 9f))
        val disjointBottom = AABB2D(Vec2(0f, -3f), Vec2(2f, -1f))
        expect(boxA.overlaps(disjointRight)).toBe(false)
        expect(boxA.overlaps(disjointLeft)).toBe(false)
        expect(boxA.overlaps(disjointTop)).toBe(false)
        expect(boxA.overlaps(disjointBottom)).toBe(false)

        val invalidInverted = AABB2D(Vec2(5f, 0f), Vec2(2f, 4f))
        val invalidNaN = AABB2D(Vec2(Float.NaN, 0f), Vec2(1f, 1f))
        expect(invalidInverted.isValid()).toBe(false)
        expect(invalidNaN.isValid()).toBe(false)

        boxA.combine(disjointRight)
        expect(boxA.lowerBound).toEqual(Vec2(0f, 0f))
        expect(boxA.upperBound).toEqual(Vec2(6f, 6f))
    }

    it("circlePolygonEdgeAndChainShapesComputeMassAABBsPointTestsAndRayCasts") {
        val xf = Transform2D(Vec2(10f, 5f), Rot(0f))

        // CircleShape2D
        val circle = CircleShape2D(radius = 2f, p = Vec2(1f, -1f))
        expect(circle.localPosition).toEqual(Vec2(1f, -1f))
        expect(circle.clone()).not.toBe(circle)
        expect(circle.testPoint(xf, Vec2(11.5f, 4f))).toBe(true)
        expect(circle.testPoint(xf, Vec2(14f, 4f))).toBe(false)

        val cAabb = AABB2D()
        circle.computeAABB(cAabb, xf)
        expect(cAabb.lowerBound).toEqual(Vec2(9f, 2f))
        expect(cAabb.upperBound).toEqual(Vec2(13f, 6f))

        val cMass = circle.computeMass(2f)
        expect(cMass.mass).toBeCloseTo((2f * PI * 4f).toFloat(), 3)
        expect(cMass.inertia > 0f).toBe(true)

        val cOut = RayCastOutput2D()
        expect(circle.rayCast(cOut, RayCastInput2D(Vec2(5f, 4f), Vec2(15f, 4f), 1f), xf)).toBe(true)
        expect(cOut.fraction).toBeCloseTo(0.4f, 3)
        expect(cOut.normal.x).toBeCloseTo(-1f, 3)
        expect(circle.rayCast(cOut, RayCastInput2D(Vec2(5f, 10f), Vec2(15f, 10f), 1f), xf)).toBe(false)
        expect(circle.rayCast(cOut, RayCastInput2D(Vec2(5f, 4f), Vec2(5f, 4f), 1f), xf)).toBe(false)

        // PolygonShape2D
        val box = PolygonShape2D().setAsBox(1f, 2f, Vec2(0f, 1f), (PI / 2.0).toFloat())
        expect(box.vertices.size).toEqual(4)
        expect(box.centroid).toEqual(Vec2(0f, 1f))
        val tri = PolygonShape2D().set(listOf(Vec2(-1f, 0f), Vec2(1f, 0f), Vec2(0f, 2f)))
        expect(tri.testPoint(Transform2D(), Vec2(0f, 0.5f))).toBe(true)
        expect(tri.testPoint(Transform2D(), Vec2(0f, 3f))).toBe(false)
        val pOut = RayCastOutput2D()
        expect(tri.rayCast(pOut, RayCastInput2D(Vec2(0f, -2f), Vec2(0f, 4f), 1f), Transform2D())).toBe(true)
        expect(pOut.normal.y).toBeCloseTo(-1f, 3)
        expect(tri.rayCast(pOut, RayCastInput2D(Vec2(5f, -2f), Vec2(5f, 4f), 1f), Transform2D())).toBe(false)
        val triMass = tri.computeMass(1f)
        expect(triMass.mass).toBeCloseTo(2f, 3)

        val emptyPoly = PolygonShape2D()
        val emptyAabb = AABB2D()
        emptyPoly.computeAABB(emptyAabb, xf)
        expect(emptyAabb.lowerBound).toEqual(Vec2(10f, 5f))
        expect(emptyPoly.computeMass(1f).mass).toEqual(0f)

        // EdgeShape2D
        val edge = EdgeShape2D().setTwoSided(Vec2(-2f, 0f), Vec2(2f, 0f))
        expect(edge.testPoint(Transform2D(), Vec2(0f, 0f))).toBe(false)
        expect(edge.computeMass(1f).mass).toEqual(0f)
        val eOut = RayCastOutput2D()
        expect(edge.rayCast(eOut, RayCastInput2D(Vec2(0f, 2f), Vec2(0f, -2f), 1f), Transform2D())).toBe(true)
        expect(eOut.fraction).toBeCloseTo(0.5f, 3)
        expect(edge.rayCast(eOut, RayCastInput2D(Vec2(0f, -2f), Vec2(0f, 2f), 1f), Transform2D())).toBe(true)
        expect(edge.rayCast(eOut, RayCastInput2D(Vec2(0f, 1f), Vec2(2f, 1f), 1f), Transform2D())).toBe(false)
        expect(edge.rayCast(eOut, RayCastInput2D(Vec2(5f, 2f), Vec2(5f, -2f), 1f), Transform2D())).toBe(false)
        val eAabb = AABB2D()
        edge.computeAABB(eAabb, Transform2D())
        expect(eAabb.lowerBound.x < -2f && eAabb.upperBound.x > 2f).toBe(true)

        // ChainShape2D
        val chain = ChainShape2D().createLoop(listOf(Vec2(0f, 0f), Vec2(4f, 0f), Vec2(4f, 4f)))
        expect(chain.vertices.size).toEqual(4)
        expect(chain.getChildEdge(0).vertex2).toEqual(Vec2(4f, 0f))
        expect(chain.testPoint(Transform2D(), Vec2(1f, 1f))).toBe(false)
        expect(chain.computeMass(1f).mass).toEqual(0f)
        val chOut = RayCastOutput2D()
        expect(chain.rayCast(chOut, RayCastInput2D(Vec2(2f, -1f), Vec2(2f, 2f), 1f), Transform2D())).toBe(true)
        expect(chain.rayCast(chOut, RayCastInput2D(Vec2(10f, -1f), Vec2(10f, 2f), 1f), Transform2D())).toBe(false)
        val chAabb = AABB2D()
        chain.computeAABB(chAabb, Transform2D())
        expect(chAabb.lowerBound).toEqual(Vec2(0f, 0f))
        expect(chAabb.upperBound).toEqual(Vec2(4f, 4f))

        val openChain = ChainShape2D().createChain(listOf(Vec2(-1f, 0f), Vec2(1f, 0f)))
        expect(openChain.vertices.size).toEqual(2)
        val emptyChain = ChainShape2D()
        emptyChain.computeAABB(chAabb, xf)
        expect(chAabb.lowerBound).toEqual(Vec2(10f, 5f))
    }
}

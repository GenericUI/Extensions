package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Upgraded pure-Kotlin CPU rigid-body 2D solver implementing exact 2D SAT for convex polygons,
 * Circle-Circle, Circle-Polygon, Edge/Chain-Circle/Polygon, 2-point Sutherland-Hodgman clipping,
 * rotational contact impulses (`r x J` with `invInertia`), Coulomb friction, `Filter2D` masks,
 * and all 5 joint types.
 */
class CpuBox2DBackend : Physics2DSolverBackend {
    override val executionMode: GpuExecutionMode = GpuExecutionMode.SOFTWARE

    private class ContactPointState(
        val worldPoint: Vec2,
        val localAnchorA: Vec2,
        val localAnchorB: Vec2,
        val depth: Float,
        var normalImpulse: Float = 0f,
        var tangentImpulse: Float = 0f
    )

    private class ActiveContactSolver(
        val contact: Contact2D,
        val points: MutableList<ContactPointState>
    )

    override fun step(
        world: World2D,
        timeStepSeconds: Float,
        velocityIterations: Int,
        positionIterations: Int
    ) {
        val dt = timeStepSeconds.coerceIn(0f, 0.1f)
        if (dt <= 0f) return

        val bodies = world.bodies
        val joints = world.joints
        val contacts = world.internalContactsMutable()

        // 1. Integrate forces & gravity into velocities and update AABBs
        for (body in bodies) {
            if (!body.isEnabled || !body.isAwake) continue
            if (body.type == BodyType2D.DYNAMIC) {
                body.linearVelocity.x += dt * (world.gravity.x * body.gravityScale + body.invMass * body.force.x)
                body.linearVelocity.y += dt * (world.gravity.y * body.gravityScale + body.invMass * body.force.y)
                if (!body.isFixedRotation) {
                    body.angularVelocity += dt * body.invInertia * body.torque
                }

                body.linearVelocity.mulLocal(1f / (1f + dt * body.linearDamping))
                body.angularVelocity *= 1f / (1f + dt * body.angularDamping)
            }
            for (fixture in body.fixtures) {
                fixture.updateAABB()
            }
        }

        // 2. Broadphase & narrowphase collision detection
        val activeSolvers = detectCollisions(world, bodies, joints, contacts)

        // 3. Solve velocity constraints
        val velIters = velocityIterations.coerceAtLeast(1)
        for (iter in 0 until velIters) {
            for (joint in joints) {
                joint.solveVelocityConstraints(dt)
            }
            for (solver in activeSolvers) {
                solveContactVelocity(solver, world.contactListener)
            }
        }

        // 4. Integrate velocities into positions
        for (body in bodies) {
            if (!body.isEnabled || !body.isAwake || body.type == BodyType2D.STATIC) continue
            val newPos = body.position + (body.linearVelocity * dt)
            val newAngle = if (body.isFixedRotation) body.angle else body.angle + body.angularVelocity * dt
            body.setTransform(newPos, newAngle)
            for (fixture in body.fixtures) {
                fixture.updateAABB()
            }
        }

        // 5. Solve position constraints (Baumgarte / NGS)
        val posIters = positionIterations.coerceAtLeast(1)
        for (iter in 0 until posIters) {
            for (joint in joints) {
                joint.solvePositionConstraints()
            }
            for (solver in activeSolvers) {
                solveContactPosition(solver)
            }
        }

        // 6. Clear accumulators & refresh AABBs
        for (body in bodies) {
            body.force.setZero()
            body.torque = 0f
            for (fixture in body.fixtures) {
                fixture.updateAABB()
            }
        }
    }

    private fun detectCollisions(
        world: World2D,
        bodies: List<Body2D>,
        joints: List<Joint2D>,
        contactsOut: MutableList<Contact2D>
    ): List<ActiveContactSolver> {
        contactsOut.clear()
        val solvers = mutableListOf<ActiveContactSolver>()

        for (i in 0 until bodies.size) {
            val bA = bodies[i]
            if (!bA.isEnabled) continue
            for (j in i + 1 until bodies.size) {
                val bB = bodies[j]
                if (!bB.isEnabled) continue
                if (bA.type == BodyType2D.STATIC && bB.type == BodyType2D.STATIC) continue
                if (!shouldBodiesCollide(bA, bB, joints)) continue

                for (fA in bA.fixtures) {
                    for (fB in bB.fixtures) {
                        if (!shouldCollide(fA, fB)) continue
                        if (!fA.aabb.overlaps(fB.aabb)) continue
                        val result = computeManifoldAndAnchors(fA, fB) ?: continue
                        val contact = Contact2D(fA, fB, result.first)
                        contactsOut.add(contact)
                        world.contactListener?.beginContact(contact)
                        if (!fA.isSensor && !fB.isSensor && contact.isEnabled) {
                            solvers.add(ActiveContactSolver(contact, result.second))
                        }
                    }
                }
            }
        }
        return solvers
    }

    private fun shouldBodiesCollide(bA: Body2D, bB: Body2D, joints: List<Joint2D>): Boolean {
        for (joint in joints) {
            if (!joint.collideConnected &&
                ((joint.bodyA === bA && joint.bodyB === bB) || (joint.bodyA === bB && joint.bodyB === bA))
            ) {
                return false
            }
        }
        return true
    }

    private fun shouldCollide(fA: Fixture2D, fB: Fixture2D): Boolean {
        if (fA.groupIndex == fB.groupIndex && fA.groupIndex != 0) {
            return fA.groupIndex > 0
        }
        return (fA.maskBits and fB.categoryBits) != 0 && (fA.categoryBits and fB.maskBits) != 0
    }

    private fun computeManifoldAndAnchors(
        fA: Fixture2D,
        fB: Fixture2D
    ): Pair<Manifold2D, MutableList<ContactPointState>>? {
        val sA = fA.shape
        val sB = fB.shape
        val xfA = fA.body.transform
        val xfB = fB.body.transform

        if (sA is CircleShape2D && sB is CircleShape2D) {
            return collideCircles(xfA, sA, xfB, sB)
        }
        if (sA is CircleShape2D && sB is PolygonShape2D) {
            return collideCirclePolygon(xfA, sA, xfB, sB, flip = false)
        }
        if (sA is PolygonShape2D && sB is CircleShape2D) {
            return collideCirclePolygon(xfB, sB, xfA, sA, flip = true)
        }
        if (sA is PolygonShape2D && sB is PolygonShape2D) {
            return collidePolygons(xfA, sA, xfB, sB)
        }
        if (sA is EdgeShape2D && sB is CircleShape2D) {
            return collideEdgeCircle(xfA, sA.vertex1, sA.vertex2, sA.radius, xfB, sB, flip = false)
        }
        if (sA is CircleShape2D && sB is EdgeShape2D) {
            return collideEdgeCircle(xfB, sB.vertex1, sB.vertex2, sB.radius, xfA, sA, flip = true)
        }
        if (sA is EdgeShape2D && sB is PolygonShape2D) {
            return collideEdgePolygon(xfA, sA.vertex1, sA.vertex2, sA.radius, xfB, sB, flip = false)
        }
        if (sA is PolygonShape2D && sB is EdgeShape2D) {
            return collideEdgePolygon(xfB, sB.vertex1, sB.vertex2, sB.radius, xfA, sA, flip = true)
        }
        if (sA is ChainShape2D) {
            return collideChainOther(xfA, sA, xfB, sB, flip = false)
        }
        if (sB is ChainShape2D) {
            return collideChainOther(xfB, sB, xfA, sA, flip = true)
        }
        return null
    }

    private fun collideChainOther(
        xfChain: Transform2D,
        chain: ChainShape2D,
        xfOther: Transform2D,
        other: Shape2D,
        flip: Boolean
    ): Pair<Manifold2D, MutableList<ContactPointState>>? {
        var best: Pair<Manifold2D, MutableList<ContactPointState>>? = null
        var bestDepth = -1f
        val verts = chain.vertices
        for (i in 0 until verts.size - 1) {
            val v1 = verts[i]
            val v2 = verts[i + 1]
            val candidate = when (other) {
                is CircleShape2D -> collideEdgeCircle(xfChain, v1, v2, chain.radius, xfOther, other, flip)
                is PolygonShape2D -> collideEdgePolygon(xfChain, v1, v2, chain.radius, xfOther, other, flip)
                else -> null
            } ?: continue
            if (candidate.first.penetrationDepth > bestDepth) {
                bestDepth = candidate.first.penetrationDepth
                best = candidate
            }
        }
        return best
    }

    private fun collideCircles(
        xfA: Transform2D,
        cA: CircleShape2D,
        xfB: Transform2D,
        cB: CircleShape2D
    ): Pair<Manifold2D, MutableList<ContactPointState>>? {
        val pA = xfA.mul(cA.p)
        val pB = xfB.mul(cB.p)
        val d = pB - pA
        val distSq = d.lengthSquared()
        val rSum = cA.radius + cB.radius
        if (distSq > rSum * rSum) return null
        val dist = sqrt(distSq)
        val normal = if (dist > 1e-6f) d * (1f / dist) else Vec2(0f, 1f)
        val depth = rSum - dist
        val worldPt = pA + normal * (cA.radius - 0.5f * depth)
        val surfA = pA + normal * cA.radius
        val surfB = pB - normal * cB.radius
        val state = ContactPointState(
            worldPoint = worldPt,
            localAnchorA = xfA.mulTrans(surfA),
            localAnchorB = xfB.mulTrans(surfB),
            depth = depth
        )
        return Manifold2D(normal = normal, points = mutableListOf(worldPt), penetrationDepth = depth) to
            mutableListOf(state)
    }

    private fun collideCirclePolygon(
        xfCircle: Transform2D,
        circle: CircleShape2D,
        xfPoly: Transform2D,
        poly: PolygonShape2D,
        flip: Boolean
    ): Pair<Manifold2D, MutableList<ContactPointState>>? {
        if (poly.vertices.size < 2) return null
        val cWorld = xfCircle.mul(circle.p)
        val cLocal = xfPoly.mulTrans(cWorld)
        val verts = poly.vertices
        val norms = poly.normals
        val count = verts.size

        var normalIndex = 0
        var maxSep = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            val s = norms[i].dot(cLocal - verts[i])
            if (s > circle.radius) return null
            if (s > maxSep) {
                maxSep = s
                normalIndex = i
            }
        }

        val v1 = verts[normalIndex]
        val v2 = verts[(normalIndex + 1) % count]

        val localClosest: Vec2
        val localNormal: Vec2
        val depth: Float

        if (maxSep < 1e-6f) {
            // Center is inside the polygon
            localNormal = norms[normalIndex].clone()
            localClosest = cLocal - localNormal * maxSep
            depth = circle.radius - maxSep
        } else {
            val edge = v2 - v1
            val edgeLenSq = edge.lengthSquared()
            val u = if (edgeLenSq > 1e-10f) ((cLocal - v1).dot(edge) / edgeLenSq).coerceIn(0f, 1f) else 0f
            localClosest = v1 + edge * u
            val diff = cLocal - localClosest
            val distSq = diff.lengthSquared()
            if (distSq > circle.radius * circle.radius) return null
            val dist = sqrt(distSq)
            localNormal = if (dist > 1e-6f) diff * (1f / dist) else norms[normalIndex].clone()
            depth = circle.radius - dist
        }

        val worldClosest = xfPoly.mul(localClosest)
        val normalPolyToCircle = xfPoly.q.mulVec(localNormal)
        val normalAtoB = if (flip) normalPolyToCircle else -normalPolyToCircle
        val surfCircle = cWorld - normalPolyToCircle * circle.radius
        val worldPt = (worldClosest + surfCircle) * 0.5f

        val state = if (!flip) {
            ContactPointState(
                worldPoint = worldPt,
                localAnchorA = xfCircle.mulTrans(surfCircle),
                localAnchorB = xfPoly.mulTrans(worldClosest),
                depth = depth
            )
        } else {
            ContactPointState(
                worldPoint = worldPt,
                localAnchorA = xfPoly.mulTrans(worldClosest),
                localAnchorB = xfCircle.mulTrans(surfCircle),
                depth = depth
            )
        }
        return Manifold2D(normal = normalAtoB, points = mutableListOf(worldPt), penetrationDepth = depth) to
            mutableListOf(state)
    }

    private fun collideEdgeCircle(
        xfEdge: Transform2D,
        ev1: Vec2,
        ev2: Vec2,
        edgeRadius: Float,
        xfCircle: Transform2D,
        circle: CircleShape2D,
        flip: Boolean
    ): Pair<Manifold2D, MutableList<ContactPointState>>? {
        val w1 = xfEdge.mul(ev1)
        val w2 = xfEdge.mul(ev2)
        val cWorld = xfCircle.mul(circle.p)
        val seg = w2 - w1
        val segLenSq = seg.lengthSquared()
        val u = if (segLenSq > 1e-10f) ((cWorld - w1).dot(seg) / segLenSq).coerceIn(0f, 1f) else 0f
        val closest = w1 + seg * u
        val diff = cWorld - closest
        val distSq = diff.lengthSquared()
        val rSum = circle.radius + edgeRadius
        if (distSq > rSum * rSum) return null
        val dist = sqrt(distSq)
        val normalEdgeToCircle = if (dist > 1e-6f) {
            diff * (1f / dist)
        } else {
            val n = Vec2(-seg.y, seg.x)
            if (n.normalize() == 0f) Vec2(0f, 1f) else n
        }
        val depth = rSum - dist
        val surfEdge = closest + normalEdgeToCircle * edgeRadius
        val surfCircle = cWorld - normalEdgeToCircle * circle.radius
        val worldPt = (surfEdge + surfCircle) * 0.5f
        val normalAtoB = if (flip) -normalEdgeToCircle else normalEdgeToCircle

        val state = if (!flip) {
            ContactPointState(
                worldPoint = worldPt,
                localAnchorA = xfEdge.mulTrans(surfEdge),
                localAnchorB = xfCircle.mulTrans(surfCircle),
                depth = depth
            )
        } else {
            ContactPointState(
                worldPoint = worldPt,
                localAnchorA = xfCircle.mulTrans(surfCircle),
                localAnchorB = xfEdge.mulTrans(surfEdge),
                depth = depth
            )
        }
        return Manifold2D(normal = normalAtoB, points = mutableListOf(worldPt), penetrationDepth = depth) to
            mutableListOf(state)
    }

    private fun collideEdgePolygon(
        xfEdge: Transform2D,
        ev1: Vec2,
        ev2: Vec2,
        edgeRadius: Float,
        xfPoly: Transform2D,
        poly: PolygonShape2D,
        flip: Boolean
    ): Pair<Manifold2D, MutableList<ContactPointState>>? {
        val eDir = ev2 - ev1
        val n = Vec2(eDir.y, -eDir.x)
        if (n.normalize() == 0f) return null
        val edgePoly = PolygonShape2D()
        edgePoly.vertices.add(ev1)
        edgePoly.vertices.add(ev2)
        edgePoly.normals.add(n)
        edgePoly.normals.add(-n)
        return if (!flip) {
            collidePolygons(xfEdge, edgePoly, xfPoly, poly, extraRadius = edgeRadius)
        } else {
            collidePolygons(xfPoly, poly, xfEdge, edgePoly, extraRadius = edgeRadius)
        }
    }

    private fun collidePolygons(
        xfA: Transform2D,
        polyA: PolygonShape2D,
        xfB: Transform2D,
        polyB: PolygonShape2D,
        extraRadius: Float = 0f
    ): Pair<Manifold2D, MutableList<ContactPointState>>? {
        if (polyA.vertices.size < 2 || polyB.vertices.size < 2) return null

        val sepA = findMaxSeparation(xfA, polyA, xfB, polyB)
        if (sepA.second > extraRadius) return null

        val sepB = findMaxSeparation(xfB, polyB, xfA, polyA)
        if (sepB.second > extraRadius) return null

        val flip: Boolean
        val refPoly: PolygonShape2D
        val incPoly: PolygonShape2D
        val xfRef: Transform2D
        val xfInc: Transform2D
        val refEdge: Int

        if (sepB.second > sepA.second + 1e-4f) {
            flip = true
            refPoly = polyB
            incPoly = polyA
            xfRef = xfB
            xfInc = xfA
            refEdge = sepB.first
        } else {
            flip = false
            refPoly = polyA
            incPoly = polyB
            xfRef = xfA
            xfInc = xfB
            refEdge = sepA.first
        }

        val countRef = refPoly.vertices.size
        val refV1 = xfRef.mul(refPoly.vertices[refEdge])
        val refV2 = xfRef.mul(refPoly.vertices[(refEdge + 1) % countRef])
        val refNormalWorld = xfRef.q.mulVec(refPoly.normals[refEdge])
        val tangent = refV2 - refV1
        if (tangent.normalize() < 1e-7f) return null

        // Find incident edge on incPoly
        val refNormalInInc = xfInc.q.mulTransVec(refNormalWorld)
        var incEdge = 0
        var minDot = Float.POSITIVE_INFINITY
        for (i in incPoly.normals.indices) {
            val d = refNormalInInc.dot(incPoly.normals[i])
            if (d < minDot) {
                minDot = d
                incEdge = i
            }
        }

        val countInc = incPoly.vertices.size
        val inc0 = xfInc.mul(incPoly.vertices[incEdge])
        val inc1 = xfInc.mul(incPoly.vertices[(incEdge + 1) % countInc])

        // Clip incident edge against reference side planes
        val sideEps = 1e-4f
        val clip1 = clipSegmentToLine(inc0, inc1, -tangent, -refV1.dot(tangent) + sideEps) ?: return null
        val clip2 = clipSegmentToLine(clip1.first, clip1.second, tangent, refV2.dot(tangent) + sideEps) ?: return null

        val manifoldNormal = if (flip) -refNormalWorld else refNormalWorld
        val worldPoints = mutableListOf<Vec2>()
        val states = mutableListOf<ContactPointState>()
        var maxDepth = 0f

        val candidates = arrayOf(clip2.first, clip2.second)
        for (cp in candidates) {
            val separation = (cp - refV1).dot(refNormalWorld) - extraRadius
            if (separation <= 0f) {
                val depth = -separation
                maxDepth = max(maxDepth, depth)
                val surfRef = cp - refNormalWorld * (separation + extraRadius)
                val surfInc = cp - refNormalWorld * extraRadius
                val mid = (surfRef + surfInc) * 0.5f
                worldPoints.add(mid)
                if (!flip) {
                    states.add(
                        ContactPointState(
                            worldPoint = mid,
                            localAnchorA = xfA.mulTrans(surfRef),
                            localAnchorB = xfB.mulTrans(surfInc),
                            depth = depth
                        )
                    )
                } else {
                    states.add(
                        ContactPointState(
                            worldPoint = mid,
                            localAnchorA = xfA.mulTrans(surfInc),
                            localAnchorB = xfB.mulTrans(surfRef),
                            depth = depth
                        )
                    )
                }
            }
        }
        if (states.isEmpty()) return null
        return Manifold2D(normal = manifoldNormal, points = worldPoints, penetrationDepth = maxDepth) to states
    }

    private fun findMaxSeparation(
        xf1: Transform2D,
        poly1: PolygonShape2D,
        xf2: Transform2D,
        poly2: PolygonShape2D
    ): Pair<Int, Float> {
        var bestEdge = 0
        var maxSep = Float.NEGATIVE_INFINITY
        for (i in poly1.normals.indices) {
            val n1World = xf1.q.mulVec(poly1.normals[i])
            val v1World = xf1.mul(poly1.vertices[i])
            val n1In2 = xf2.q.mulTransVec(n1World)

            var bestDot = Float.POSITIVE_INFINITY
            var supportLocal = poly2.vertices[0]
            for (v in poly2.vertices) {
                val d = v.dot(n1In2)
                if (d < bestDot) {
                    bestDot = d
                    supportLocal = v
                }
            }
            val supportWorld = xf2.mul(supportLocal)
            val sep = (supportWorld - v1World).dot(n1World)
            if (sep > maxSep) {
                maxSep = sep
                bestEdge = i
            }
        }
        return bestEdge to maxSep
    }

    private fun clipSegmentToLine(
        v0: Vec2,
        v1: Vec2,
        normal: Vec2,
        offset: Float
    ): Pair<Vec2, Vec2>? {
        val d0 = normal.dot(v0) - offset
        val d1 = normal.dot(v1) - offset
        val out = mutableListOf<Vec2>()
        if (d0 <= 0f) out.add(v0)
        if (d1 <= 0f) out.add(v1)
        if (d0 * d1 < 0f) {
            val interp = d0 / (d0 - d1)
            out.add(v0 + (v1 - v0) * interp)
        }
        if (out.size < 2) return null
        return out[0] to out[1]
    }

    private fun solveContactVelocity(solver: ActiveContactSolver, listener: ContactListener2D?) {
        val contact = solver.contact
        val bA = contact.fixtureA.body
        val bB = contact.fixtureB.body
        val invMA = bA.invMass
        val invMB = bB.invMass
        val invIA = if (bA.isFixedRotation) 0f else bA.invInertia
        val invIB = if (bB.isFixedRotation) 0f else bB.invInertia
        if (invMA + invMB + invIA + invIB <= 0f) return

        val normal = contact.manifold.normal
        val tangent = Vec2(normal.y, -normal.x)
        val e = contact.restitution
        val friction = contact.friction
        val count = solver.points.size
        val normalImpulses = FloatArray(2)
        val tangentImpulses = FloatArray(2)

        for (idx in 0 until count) {
            val cp = solver.points[idx]
            val rA = cp.worldPoint - bA.worldCenter
            val rB = cp.worldPoint - bB.worldCenter

            // Relative velocity at contact point
            val vAx = bA.linearVelocity.x - bA.angularVelocity * rA.y
            val vAy = bA.linearVelocity.y + bA.angularVelocity * rA.x
            val vBx = bB.linearVelocity.x - bB.angularVelocity * rB.y
            val vBy = bB.linearVelocity.y + bB.angularVelocity * rB.x
            val rvx = vBx - vAx
            val rvy = vBy - vAy

            val vn = rvx * normal.x + rvy * normal.y
            val rnA = rA.x * normal.y - rA.y * normal.x
            val rnB = rB.x * normal.y - rB.y * normal.x
            val kN = invMA + invMB + invIA * rnA * rnA + invIB * rnB * rnB
            val massN = if (kN > 1e-8f) 1f / kN else 0f

            val bounceBias = if (vn < -0.5f) -e * vn else 0f
            val dJn = massN * (-vn + bounceBias)
            val newJn = max(0f, cp.normalImpulse + dJn)
            val deltaJn = newJn - cp.normalImpulse
            cp.normalImpulse = newJn

            val px = normal.x * deltaJn
            val py = normal.y * deltaJn
            bA.linearVelocity.x -= px * invMA
            bA.linearVelocity.y -= py * invMA
            bA.angularVelocity -= invIA * (rA.x * py - rA.y * px)
            bB.linearVelocity.x += px * invMB
            bB.linearVelocity.y += py * invMB
            bB.angularVelocity += invIB * (rB.x * py - rB.y * px)

            // Coulomb friction along tangent
            val tvAx = bA.linearVelocity.x - bA.angularVelocity * rA.y
            val tvAy = bA.linearVelocity.y + bA.angularVelocity * rA.x
            val tvBx = bB.linearVelocity.x - bB.angularVelocity * rB.y
            val tvBy = bB.linearVelocity.y + bB.angularVelocity * rB.x
            val trvx = tvBx - tvAx
            val trvy = tvBy - tvAy
            val vt = trvx * tangent.x + trvy * tangent.y - contact.tangentSpeed
            val rtA = rA.x * tangent.y - rA.y * tangent.x
            val rtB = rB.x * tangent.y - rB.y * tangent.x
            val kT = invMA + invMB + invIA * rtA * rtA + invIB * rtB * rtB
            val massT = if (kT > 1e-8f) 1f / kT else 0f

            val dJt = -vt * massT
            val maxJt = friction * newJn
            val newJt = (cp.tangentImpulse + dJt).coerceIn(-maxJt, maxJt)
            val deltaJt = newJt - cp.tangentImpulse
            cp.tangentImpulse = newJt

            val fx = tangent.x * deltaJt
            val fy = tangent.y * deltaJt
            bA.linearVelocity.x -= fx * invMA
            bA.linearVelocity.y -= fy * invMA
            bA.angularVelocity -= invIA * (rA.x * fy - rA.y * fx)
            bB.linearVelocity.x += fx * invMB
            bB.linearVelocity.y += fy * invMB
            bB.angularVelocity += invIB * (rB.x * fy - rB.y * fx)

            if (idx < 2) {
                normalImpulses[idx] = cp.normalImpulse
                tangentImpulses[idx] = cp.tangentImpulse
            }
        }

        listener?.postSolve(
            contact,
            ContactImpulse2D(
                normalImpulses = normalImpulses,
                tangentImpulses = tangentImpulses,
                count = min(count, 2)
            )
        )
    }

    private fun solveContactPosition(solver: ActiveContactSolver) {
        val contact = solver.contact
        val bA = contact.fixtureA.body
        val bB = contact.fixtureB.body
        val invMA = bA.invMass
        val invMB = bB.invMass
        val invIA = if (bA.isFixedRotation) 0f else bA.invInertia
        val invIB = if (bB.isFixedRotation) 0f else bB.invInertia
        if (invMA + invMB + invIA + invIB <= 0f) return

        val normal = contact.manifold.normal
        val slop = 0.005f
        val percent = 0.4f

        for (cp in solver.points) {
            val wA = bA.transform.mul(cp.localAnchorA)
            val wB = bB.transform.mul(cp.localAnchorB)
            val separation = (wB.x - wA.x) * normal.x + (wB.y - wA.y) * normal.y
            val c = (percent * (separation + slop)).coerceIn(-0.2f, 0f)
            if (c >= 0f) continue

            val rA = wA - bA.worldCenter
            val rB = wB - bB.worldCenter
            val rnA = rA.x * normal.y - rA.y * normal.x
            val rnB = rB.x * normal.y - rB.y * normal.x
            val k = invMA + invMB + invIA * rnA * rnA + invIB * rnB * rnB
            if (k <= 1e-8f) continue

            val impulse = -c / k
            val px = normal.x * impulse
            val py = normal.y * impulse

            if (bA.type == BodyType2D.DYNAMIC) {
                val nextAngleA = if (bA.isFixedRotation) bA.angle else bA.angle - invIA * (rA.x * py - rA.y * px)
                bA.setTransform(Vec2(bA.position.x - px * invMA, bA.position.y - py * invMA), nextAngleA)
            }
            if (bB.type == BodyType2D.DYNAMIC) {
                val nextAngleB = if (bB.isFixedRotation) bB.angle else bB.angle + invIB * (rB.x * py - rB.y * px)
                bB.setTransform(Vec2(bB.position.x + px * invMB, bB.position.y + py * invMB), nextAngleB)
            }
        }
    }
}

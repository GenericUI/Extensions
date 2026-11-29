package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Upgraded pure-Kotlin CPU rigid-body 3D solver supporting Sphere-Sphere, Sphere-OBB,
 * full 15-axis OBB-OBB SAT with face clipping, Capsule/Cylinder/ConvexHull GJK+EPA,
 * world-space inverse inertia tensor `R * diag(invI) * R^T`, angular impulses (`r x J`),
 * translation/rotation locks, collision/solver group masks, joints, and Three.js [Object3D] sync.
 */
class CpuBox3DBackend : Physics3DSolverBackend {
    override val executionMode: GpuExecutionMode = GpuExecutionMode.SOFTWARE

    private class PointState3D(
        val worldPoint: Vec3,
        val localAnchorA: Vec3,
        val localAnchorB: Vec3,
        val depth: Float,
        var normalImpulse: Float = 0f,
        var tangentImpulse1: Float = 0f,
        var tangentImpulse2: Float = 0f
    )

    private class ActiveManifoldSolver3D(
        val manifold: ContactManifold3D,
        val t1: Vec3,
        val t2: Vec3,
        val points: MutableList<PointState3D>
    )

    override fun step(world: World3D, dtSeconds: Float) {
        if (dtSeconds <= 0f) return
        val bodies = world.bodies
        val joints = world.joints

        // 1. Integrate forces -> velocities (with world-space inverse inertia tensor & axis locks)
        for (b in bodies) {
            if (b.type != BodyType3D.DYNAMIC || !b.isAwake) continue

            val gx = world.gravity.x * b.gravityScale
            val gy = world.gravity.y * b.gravityScale
            val gz = world.gravity.z * b.gravityScale

            if (!b.lockTranslationsX) b.linearVelocity.x += (gx + b.forceAccumulator.x * b.invMass) * dtSeconds
            if (!b.lockTranslationsY) b.linearVelocity.y += (gy + b.forceAccumulator.y * b.invMass) * dtSeconds
            if (!b.lockTranslationsZ) b.linearVelocity.z += (gz + b.forceAccumulator.z * b.invMass) * dtSeconds

            val dOmega = applyWorldInvInertia(b, b.torqueAccumulator * dtSeconds)
            if (!b.lockRotationsX) b.angularVelocity.x += dOmega.x
            if (!b.lockRotationsY) b.angularVelocity.y += dOmega.y
            if (!b.lockRotationsZ) b.angularVelocity.z += dOmega.z

            val linDamp = 1f / (1f + dtSeconds * b.linearDamping)
            val angDamp = 1f / (1f + dtSeconds * b.angularDamping)
            b.linearVelocity.mulLocal(linDamp)
            b.angularVelocity.mulLocal(angDamp)

            if (b.lockTranslationsX) b.linearVelocity.x = 0f
            if (b.lockTranslationsY) b.linearVelocity.y = 0f
            if (b.lockTranslationsZ) b.linearVelocity.z = 0f
            if (b.lockRotationsX) b.angularVelocity.x = 0f
            if (b.lockRotationsY) b.angularVelocity.y = 0f
            if (b.lockRotationsZ) b.angularVelocity.z = 0f
        }

        // 2. Broadphase & narrowphase collision detection
        val activeSolvers = detectCollisions(world, bodies, joints)

        // 3. Solve velocity constraints
        val velIters = world.velocityIterations.coerceAtLeast(1)
        repeat(velIters) {
            for (joint in joints) {
                joint.solveVelocityConstraints(dtSeconds)
            }
            for (solver in activeSolvers) {
                solveManifoldVelocity(solver)
            }
        }

        // 4. Integrate velocities -> positions & rotations
        for (b in bodies) {
            if (b.type == BodyType3D.STATIC || !b.isAwake) continue
            if (!b.lockTranslationsX) b.transform.position.x += b.linearVelocity.x * dtSeconds
            if (!b.lockTranslationsY) b.transform.position.y += b.linearVelocity.y * dtSeconds
            if (!b.lockTranslationsZ) b.transform.position.z += b.linearVelocity.z * dtSeconds

            val omega = Vec3(
                if (b.lockRotationsX) 0f else b.angularVelocity.x,
                if (b.lockRotationsY) 0f else b.angularVelocity.y,
                if (b.lockRotationsZ) 0f else b.angularVelocity.z
            )
            b.transform.rotation.integrateAngularVelocity(omega, dtSeconds)
            b.forceAccumulator.set(0f, 0f, 0f)
            b.torqueAccumulator.set(0f, 0f, 0f)
        }

        // 5. Solve position constraints
        val posIters = world.positionIterations.coerceAtLeast(1)
        repeat(posIters) {
            for (joint in joints) {
                joint.solvePositionConstraints()
            }
            for (solver in activeSolvers) {
                solveManifoldPosition(solver)
            }
        }

        // 6. Synchronize bound Three.js Object3D instances
        for (b in bodies) {
            b.boundObject3D?.let { b.syncToThreeObject3D(it) }
        }
    }

    private fun detectCollisions(
        world: World3D,
        bodies: List<RigidBody3D>,
        joints: List<Joint3D>
    ): List<ActiveManifoldSolver3D> {
        val manifoldsOut = world.internalManifoldsMutable()
        val prevPairs = world.internalPreviousCollisionPairsMutable()
        manifoldsOut.clear()

        val currentPairs = mutableSetOf<Pair<Collider3D, Collider3D>>()
        val solvers = mutableListOf<ActiveManifoldSolver3D>()

        for (i in 0 until bodies.size) {
            val bodyA = bodies[i]
            for (j in i + 1 until bodies.size) {
                val bodyB = bodies[j]
                if (bodyA.type == BodyType3D.STATIC && bodyB.type == BodyType3D.STATIC) continue
                if (!shouldBodiesCollide(bodyA, bodyB, joints)) continue

                for (colA in bodyA.colliders) {
                    val aabbA = colA.computeWorldAABB()
                    for (colB in bodyB.colliders) {
                        if ((colA.collisionGroups and colB.solverGroups) == 0 &&
                            (colB.collisionGroups and colA.solverGroups) == 0
                        ) continue

                        val aabbB = colB.computeWorldAABB()
                        if (!aabbA.overlaps(aabbB)) continue

                        val result = computeManifoldAndPoints(colA, colB) ?: continue
                        val manifold = result.first
                        val pair = Pair(colA, colB)
                        currentPairs.add(pair)

                        if (colA.isSensor || colB.isSensor) {
                            if (pair !in prevPairs) {
                                val sensor = if (colA.isSensor) colA else colB
                                val other = if (colA.isSensor) colB else colA
                                world.collisionListener?.onSensorEnter(sensor, other)
                            }
                        } else {
                            manifoldsOut.add(manifold)
                            solvers.add(result.second)
                            if (pair !in prevPairs) {
                                world.collisionListener?.onCollisionEnter(manifold)
                            } else {
                                world.collisionListener?.onCollisionStay(manifold)
                            }
                        }
                    }
                }
            }
        }

        for (oldPair in prevPairs) {
            if (oldPair !in currentPairs) {
                val (colA, colB) = oldPair
                if (colA.isSensor || colB.isSensor) {
                    val sensor = if (colA.isSensor) colA else colB
                    val other = if (colA.isSensor) colB else colA
                    world.collisionListener?.onSensorExit(sensor, other)
                } else {
                    world.collisionListener?.onCollisionExit(colA, colB)
                }
            }
        }

        prevPairs.clear()
        prevPairs.addAll(currentPairs)
        return solvers
    }

    private fun shouldBodiesCollide(bA: RigidBody3D, bB: RigidBody3D, joints: List<Joint3D>): Boolean {
        for (joint in joints) {
            if (!joint.collideConnected &&
                ((joint.bodyA === bA && joint.bodyB === bB) || (joint.bodyA === bB && joint.bodyB === bA))
            ) {
                return false
            }
        }
        return true
    }

    internal fun computeManifold(colA: Collider3D, colB: Collider3D): ContactManifold3D? =
        computeManifoldAndPoints(colA, colB)?.first

    private fun computeManifoldAndPoints(
        colA: Collider3D,
        colB: Collider3D
    ): Pair<ContactManifold3D, ActiveManifoldSolver3D>? {
        val tfA = colA.worldTransform()
        val tfB = colB.worldTransform()
        val sA = colA.shape
        val sB = colB.shape

        if (sA is SphereShape3D && sB is SphereShape3D) {
            return collideSphereSphere(colA, sA, tfA, colB, sB, tfB)
        }
        if (sA is SphereShape3D && sB is BoxShape3D) {
            return collideSphereBox(colA, sA, tfA, colB, sB, tfB, flip = false)
        }
        if (sA is BoxShape3D && sB is SphereShape3D) {
            return collideSphereBox(colB, sB, tfB, colA, sA, tfA, flip = true)
        }
        if (sA is BoxShape3D && sB is BoxShape3D) {
            return collideBoxBox(colA, sA, tfA, colB, sB, tfB)
        }
        if (sA is CapsuleShape3D && sB is SphereShape3D) {
            return collideCapsuleSphere(colA, sA, tfA, colB, sB, tfB, flip = false)
        }
        if (sA is SphereShape3D && sB is CapsuleShape3D) {
            return collideCapsuleSphere(colB, sB, tfB, colA, sA, tfA, flip = true)
        }
        if (sA is CapsuleShape3D && sB is CapsuleShape3D) {
            return collideCapsuleCapsule(colA, sA, tfA, colB, sB, tfB)
        }
        if (sA is HeightfieldShape3D || sB is HeightfieldShape3D) {
            return collideHeightfieldOther(colA, tfA, colB, tfB)
        }
        if (sA is TriMeshShape3D || sB is TriMeshShape3D) {
            return collideTriMeshOther(colA, tfA, colB, tfB)
        }

        // General convex pairs (ConvexHull, Cylinder, Capsule-Box, etc.) via GJK + EPA
        return collideConvexGjkEpa(colA, sA, tfA, colB, sB, tfB)
    }

    private fun buildBasis(normal: Vec3): Pair<Vec3, Vec3> {
        val ref = if (abs(normal.x) < 0.577f) Vec3(1f, 0f, 0f) else Vec3(0f, 1f, 0f)
        val t1 = normal.cross(ref).normalized()
        val t2 = normal.cross(t1).normalized()
        return t1 to t2
    }

    private fun makeSolverResult(
        colA: Collider3D,
        colB: Collider3D,
        normalAtoB: Vec3,
        pts: List<Triple<Vec3, Vec3, Float>>
    ): Pair<ContactManifold3D, ActiveManifoldSolver3D> {
        val n = normalAtoB.normalized()
        val (t1, t2) = buildBasis(n)
        val cpList = mutableListOf<ContactPoint3D>()
        val stateList = mutableListOf<PointState3D>()
        val bodyA = colA.body
        val bodyB = colB.body
        for ((pA, pB, depth) in pts) {
            val mid = (pA + pB) * 0.5f
            cpList.add(ContactPoint3D(pA, pB, depth))
            stateList.add(
                PointState3D(
                    worldPoint = mid,
                    localAnchorA = bodyA.transform.inverseTransformPoint(pA),
                    localAnchorB = bodyB.transform.inverseTransformPoint(pB),
                    depth = depth
                )
            )
        }
        val manifold = ContactManifold3D(colA, colB, n, cpList)
        return manifold to ActiveManifoldSolver3D(manifold, t1, t2, stateList)
    }

    private fun collideSphereSphere(
        colA: Collider3D, sA: SphereShape3D, tfA: Transform3D,
        colB: Collider3D, sB: SphereShape3D, tfB: Transform3D
    ): Pair<ContactManifold3D, ActiveManifoldSolver3D>? {
        val delta = tfB.position - tfA.position
        val distSq = delta.lengthSq()
        val radSum = sA.radius + sB.radius
        if (distSq >= radSum * radSum) return null
        val dist = sqrt(distSq)
        val normal = if (dist > 1e-6f) delta / dist else Vec3.UNIT_Y
        val depth = radSum - dist
        val ptA = tfA.position + normal * sA.radius
        val ptB = tfB.position - normal * sB.radius
        return makeSolverResult(colA, colB, normal, listOf(Triple(ptA, ptB, depth)))
    }

    private fun collideSphereBox(
        sphereCol: Collider3D, sphere: SphereShape3D, tfSphere: Transform3D,
        boxCol: Collider3D, box: BoxShape3D, tfBox: Transform3D,
        flip: Boolean
    ): Pair<ContactManifold3D, ActiveManifoldSolver3D>? {
        val localCenter = tfBox.inverseTransformPoint(tfSphere.position)
        val hx = box.halfExtents.x
        val hy = box.halfExtents.y
        val hz = box.halfExtents.z
        val clamped = Vec3(
            localCenter.x.coerceIn(-hx, hx),
            localCenter.y.coerceIn(-hy, hy),
            localCenter.z.coerceIn(-hz, hz)
        )
        val diffLocal = localCenter - clamped
        val distSq = diffLocal.lengthSq()
        if (distSq >= sphere.radius * sphere.radius) return null

        val normalFromBoxToSphere: Vec3
        val closestWorld: Vec3
        val depth: Float

        if (distSq > 1e-10f) {
            val dist = sqrt(distSq)
            normalFromBoxToSphere = tfBox.transformVector(diffLocal / dist).normalized()
            closestWorld = tfBox.transformPoint(clamped)
            depth = sphere.radius - dist
        } else {
            // Sphere center is inside box -> pick closest face
            val dx = hx - abs(localCenter.x)
            val dy = hy - abs(localCenter.y)
            val dz = hz - abs(localCenter.z)
            val localFaceNormal: Vec3
            val facePos = localCenter.clone()
            when {
                dx <= dy && dx <= dz -> {
                    val sx = if (localCenter.x >= 0f) 1f else -1f
                    localFaceNormal = Vec3(sx, 0f, 0f)
                    facePos.x = sx * hx
                    depth = sphere.radius + dx
                }
                dy <= dx && dy <= dz -> {
                    val sy = if (localCenter.y >= 0f) 1f else -1f
                    localFaceNormal = Vec3(0f, sy, 0f)
                    facePos.y = sy * hy
                    depth = sphere.radius + dy
                }
                else -> {
                    val sz = if (localCenter.z >= 0f) 1f else -1f
                    localFaceNormal = Vec3(0f, 0f, sz)
                    facePos.z = sz * hz
                    depth = sphere.radius + dz
                }
            }
            normalFromBoxToSphere = tfBox.transformVector(localFaceNormal).normalized()
            closestWorld = tfBox.transformPoint(facePos)
        }

        val ptSphere = tfSphere.position - normalFromBoxToSphere * sphere.radius
        return if (!flip) {
            makeSolverResult(sphereCol, boxCol, -normalFromBoxToSphere, listOf(Triple(ptSphere, closestWorld, depth)))
        } else {
            makeSolverResult(boxCol, sphereCol, normalFromBoxToSphere, listOf(Triple(closestWorld, ptSphere, depth)))
        }
    }

    private fun collideCapsuleSphere(
        capCol: Collider3D, cap: CapsuleShape3D, tfCap: Transform3D,
        sphCol: Collider3D, sph: SphereShape3D, tfSph: Transform3D,
        flip: Boolean
    ): Pair<ContactManifold3D, ActiveManifoldSolver3D>? {
        val a0 = tfCap.transformPoint(Vec3(0f, -cap.halfHeight, 0f))
        val a1 = tfCap.transformPoint(Vec3(0f, cap.halfHeight, 0f))
        val seg = a1 - a0
        val segLenSq = seg.lengthSq()
        val u = if (segLenSq > 1e-10f) ((tfSph.position - a0).dot(seg) / segLenSq).coerceIn(0f, 1f) else 0.5f
        val closest = a0 + seg * u
        val d = tfSph.position - closest
        val distSq = d.lengthSq()
        val rSum = cap.radius + sph.radius
        if (distSq >= rSum * rSum) return null
        val dist = sqrt(distSq)
        val nCapToSph = if (dist > 1e-6f) d / dist else Vec3.UNIT_Y
        val depth = rSum - dist
        val ptCap = closest + nCapToSph * cap.radius
        val ptSph = tfSph.position - nCapToSph * sph.radius
        return if (!flip) {
            makeSolverResult(capCol, sphCol, nCapToSph, listOf(Triple(ptCap, ptSph, depth)))
        } else {
            makeSolverResult(sphCol, capCol, -nCapToSph, listOf(Triple(ptSph, ptCap, depth)))
        }
    }

    private fun collideCapsuleCapsule(
        colA: Collider3D, capA: CapsuleShape3D, tfA: Transform3D,
        colB: Collider3D, capB: CapsuleShape3D, tfB: Transform3D
    ): Pair<ContactManifold3D, ActiveManifoldSolver3D>? {
        val p0 = tfA.transformPoint(Vec3(0f, -capA.halfHeight, 0f))
        val p1 = tfA.transformPoint(Vec3(0f, capA.halfHeight, 0f))
        val q0 = tfB.transformPoint(Vec3(0f, -capB.halfHeight, 0f))
        val q1 = tfB.transformPoint(Vec3(0f, capB.halfHeight, 0f))
        val (cA, cB) = closestPointsBetweenSegments(p0, p1, q0, q1)
        val d = cB - cA
        val distSq = d.lengthSq()
        val rSum = capA.radius + capB.radius
        if (distSq >= rSum * rSum) return null
        val dist = sqrt(distSq)
        val normal = if (dist > 1e-6f) d / dist else Vec3.UNIT_Y
        val depth = rSum - dist
        val ptA = cA + normal * capA.radius
        val ptB = cB - normal * capB.radius
        return makeSolverResult(colA, colB, normal, listOf(Triple(ptA, ptB, depth)))
    }

    private fun collideBoxBox(
        colA: Collider3D, boxA: BoxShape3D, tfA: Transform3D,
        colB: Collider3D, boxB: BoxShape3D, tfB: Transform3D
    ): Pair<ContactManifold3D, ActiveManifoldSolver3D>? {
        val axesA = arrayOf(
            tfA.transformVector(Vec3.UNIT_X).normalized(),
            tfA.transformVector(Vec3.UNIT_Y).normalized(),
            tfA.transformVector(Vec3.UNIT_Z).normalized()
        )
        val axesB = arrayOf(
            tfB.transformVector(Vec3.UNIT_X).normalized(),
            tfB.transformVector(Vec3.UNIT_Y).normalized(),
            tfB.transformVector(Vec3.UNIT_Z).normalized()
        )
        val eA = floatArrayOf(boxA.halfExtents.x, boxA.halfExtents.y, boxA.halfExtents.z)
        val eB = floatArrayOf(boxB.halfExtents.x, boxB.halfExtents.y, boxB.halfExtents.z)
        val t = tfB.position - tfA.position

        var minPen = Float.POSITIVE_INFINITY
        var bestAxisIdx = -1
        var bestAxis = Vec3.UNIT_Y

        fun testAxis(axis: Vec3, idx: Int, bias: Float, addBias: Float = 0f): Boolean {
            val lenSq = axis.lengthSq()
            if (lenSq < 1e-8f) return true
            val n = axis / sqrt(lenSq)
            val rA = eA[0] * abs(n.dot(axesA[0])) + eA[1] * abs(n.dot(axesA[1])) + eA[2] * abs(n.dot(axesA[2]))
            val rB = eB[0] * abs(n.dot(axesB[0])) + eB[1] * abs(n.dot(axesB[1])) + eB[2] * abs(n.dot(axesB[2]))
            val dist = abs(t.dot(n))
            val pen = (rA + rB) - dist
            if (pen <= 0f) return false
            if (pen * bias + addBias < minPen) {
                minPen = pen
                bestAxisIdx = idx
                bestAxis = if (t.dot(n) >= 0f) n else -n
            }
            return true
        }

        for (i in 0..2) {
            if (!testAxis(axesA[i], i, 1f, 0f)) return null
        }
        for (j in 0..2) {
            if (!testAxis(axesB[j], 3 + j, 1f, 1e-4f)) return null
        }
        // Slight bias (1.01f) on edge-edge axes favors face-face stability
        for (i in 0..2) {
            for (j in 0..2) {
                if (!testAxis(axesA[i].cross(axesB[j]), 6 + i * 3 + j, 1.01f, 1e-4f)) return null
            }
        }
        if (bestAxisIdx < 0) return null

        if (bestAxisIdx < 6) {
            // Face contact: clip incident box face against reference box side planes
            val refIsA = bestAxisIdx < 3
            val refCenter = if (refIsA) tfA.position else tfB.position
            val incCenter = if (refIsA) tfB.position else tfA.position
            val refAxes = if (refIsA) axesA else axesB
            val incAxes = if (refIsA) axesB else axesA
            val refExt = if (refIsA) eA else eB
            val incExt = if (refIsA) eB else eA
            val refAxisLocal = if (refIsA) bestAxisIdx else bestAxisIdx - 3
            val refNormal = if (refIsA) bestAxis else -bestAxis // points from ref toward inc

            val uIdx = (refAxisLocal + 1) % 3
            val vIdx = (refAxisLocal + 2) % 3
            val refFaceCenter = refCenter + refNormal * refExt[refAxisLocal]

            // Find incident face on inc box most anti-parallel to refNormal
            var incFaceAxis = 0
            var incFaceSign = 1f
            var maxAbsDot = -1f
            for (k in 0..2) {
                val d = incAxes[k].dot(refNormal)
                if (abs(d) > maxAbsDot) {
                    maxAbsDot = abs(d)
                    incFaceAxis = k
                    incFaceSign = if (d > 0f) -1f else 1f
                }
            }

            val iU = (incFaceAxis + 1) % 3
            val iV = (incFaceAxis + 2) % 3
            val incFaceCenter = incCenter + incAxes[incFaceAxis] * (incFaceSign * incExt[incFaceAxis])
            val incU = incAxes[iU] * incExt[iU]
            val incV = incAxes[iV] * incExt[iV]

            var poly = listOf(
                incFaceCenter - incU - incV,
                incFaceCenter + incU - incV,
                incFaceCenter + incU + incV,
                incFaceCenter - incU + incV
            )

            // Clip polygon against the 4 side planes of the reference face
            val sideEps = 1e-4f
            val sideAxes = arrayOf(refAxes[uIdx], -refAxes[uIdx], refAxes[vIdx], -refAxes[vIdx])
            val sideOffsets = floatArrayOf(
                refFaceCenter.dot(refAxes[uIdx]) + refExt[uIdx] + sideEps,
                refFaceCenter.dot(-refAxes[uIdx]) + refExt[uIdx] + sideEps,
                refFaceCenter.dot(refAxes[vIdx]) + refExt[vIdx] + sideEps,
                refFaceCenter.dot(-refAxes[vIdx]) + refExt[vIdx] + sideEps
            )
            for (s in 0..3) {
                poly = clipPolygonToPlane(poly, sideAxes[s], sideOffsets[s])
                if (poly.isEmpty()) break
            }

            val refPlaneD = refFaceCenter.dot(refNormal)
            val keptPts = ArrayList<Vec3>(8)
            val contacts = ArrayList<Triple<Vec3, Vec3, Float>>(8)
            for (pt in poly) {
                val sep = pt.dot(refNormal) - refPlaneD
                if (sep <= 1e-4f) {
                    var duplicate = false
                    for (existing in keptPts) {
                        if ((pt - existing).lengthSq() < 1e-4f) {
                            duplicate = true
                            break
                        }
                    }
                    if (duplicate) continue
                    keptPts.add(pt)
                    val depth = max(0f, -sep)
                    val ptOnRef = pt - refNormal * sep
                    if (refIsA) {
                        contacts.add(Triple(ptOnRef, pt, depth))
                    } else {
                        contacts.add(Triple(pt, ptOnRef, depth))
                    }
                }
            }
            if (contacts.isNotEmpty()) {
                val reduced = if (contacts.size <= 4) {
                    contacts
                } else {
                    val n = contacts.size
                    listOf(contacts[0], contacts[n / 4], contacts[n / 2], contacts[(3 * n) / 4])
                }
                return makeSolverResult(colA, colB, bestAxis, reduced)
            }
            // Fallback single point along refNormal
            val fallbackA = tfA.position + bestAxis * minPen
            val fallbackB = tfB.position
            return makeSolverResult(colA, colB, bestAxis, listOf(Triple(fallbackA, fallbackB, minPen)))
        } else {
            // Edge-edge contact
            val edgeIdx = bestAxisIdx - 6
            val aEdgeAxis = edgeIdx / 3
            val bEdgeAxis = edgeIdx % 3
            val ptOnA = supportBoxEdgePoint(tfA.position, axesA, eA, aEdgeAxis, bestAxis)
            val ptOnB = supportBoxEdgePoint(tfB.position, axesB, eB, bEdgeAxis, -bestAxis)
            val a0 = ptOnA - axesA[aEdgeAxis] * eA[aEdgeAxis]
            val a1 = ptOnA + axesA[aEdgeAxis] * eA[aEdgeAxis]
            val b0 = ptOnB - axesB[bEdgeAxis] * eB[bEdgeAxis]
            val b1 = ptOnB + axesB[bEdgeAxis] * eB[bEdgeAxis]
            val (cA, cB) = closestPointsBetweenSegments(a0, a1, b0, b1)
            return makeSolverResult(colA, colB, bestAxis, listOf(Triple(cA, cB, minPen)))
        }
    }

    private fun supportBoxEdgePoint(
        center: Vec3,
        axes: Array<Vec3>,
        ext: FloatArray,
        edgeAxis: Int,
        dir: Vec3
    ): Vec3 {
        val res = center.clone()
        for (k in 0..2) {
            if (k == edgeAxis) continue
            val s = if (axes[k].dot(dir) >= 0f) 1f else -1f
            res.addLocal(axes[k] * (s * ext[k]))
        }
        return res
    }

    private fun clipPolygonToPlane(poly: List<Vec3>, normal: Vec3, offset: Float): List<Vec3> {
        if (poly.isEmpty()) return emptyList()
        val out = mutableListOf<Vec3>()
        var prev = poly.last()
        var prevD = normal.dot(prev) - offset
        for (curr in poly) {
            val currD = normal.dot(curr) - offset
            if (currD <= 0f) {
                if (prevD > 0f) {
                    val t = prevD / (prevD - currD)
                    out.add(prev + (curr - prev) * t)
                }
                out.add(curr)
            } else if (prevD <= 0f) {
                val t = prevD / (prevD - currD)
                out.add(prev + (curr - prev) * t)
            }
            prev = curr
            prevD = currD
        }
        return out
    }

    private fun collideHeightfieldOther(
        colA: Collider3D, tfA: Transform3D,
        colB: Collider3D, tfB: Transform3D
    ): Pair<ContactManifold3D, ActiveManifoldSolver3D>? {
        val hfIsA = colA.shape is HeightfieldShape3D
        val hfCol = if (hfIsA) colA else colB
        val otherCol = if (hfIsA) colB else colA
        val hf = hfCol.shape as HeightfieldShape3D
        val tfHf = if (hfIsA) tfA else tfB
        val tfOther = if (hfIsA) tfB else tfA
        val lowest = otherCol.shape.supportPoint(tfOther, Vec3(0f, -1f, 0f))
        val localPt = tfHf.inverseTransformPoint(lowest)
        val groundH = hf.sampleHeightAtLocal(localPt.x, localPt.z)
        val depth = groundH - localPt.y
        if (depth <= 0f) return null
        val worldGround = tfHf.transformPoint(Vec3(localPt.x, groundH, localPt.z))
        val normalHfToOther = tfHf.transformVector(Vec3.UNIT_Y).normalized()
        return if (hfIsA) {
            makeSolverResult(colA, colB, normalHfToOther, listOf(Triple(worldGround, lowest, depth)))
        } else {
            makeSolverResult(colA, colB, -normalHfToOther, listOf(Triple(lowest, worldGround, depth)))
        }
    }

    private fun collideTriMeshOther(
        colA: Collider3D, tfA: Transform3D,
        colB: Collider3D, tfB: Transform3D
    ): Pair<ContactManifold3D, ActiveManifoldSolver3D>? {
        val meshIsA = colA.shape is TriMeshShape3D
        val meshCol = if (meshIsA) colA else colB
        val otherCol = if (meshIsA) colB else colA
        val mesh = meshCol.shape as TriMeshShape3D
        val tfMesh = if (meshIsA) tfA else tfB
        val tfOther = if (meshIsA) tfB else tfA
        val otherAabb = otherCol.shape.computeAABB(tfOther)
        val otherCenter = otherAabb.center
        val otherExt = otherAabb.extents

        var bestDepth = -1f
        var bestNormal = Vec3.UNIT_Y
        var bestMeshPt = Vec3()
        var bestOtherPt = Vec3()

        val idx = mesh.indices
        val verts = mesh.vertices
        var i = 0
        while (i + 2 < idx.size) {
            val v0 = tfMesh.transformPoint(verts[idx[i]])
            val v1 = tfMesh.transformPoint(verts[idx[i + 1]])
            val v2 = tfMesh.transformPoint(verts[idx[i + 2]])
            val triN = (v1 - v0).cross(v2 - v0)
            if (triN.lengthSq() > 1e-10f) {
                val n = triN.normalized()
                val closestTri = closestPointOnTriangle(otherCenter, v0, v1, v2)
                val supOther = otherCol.shape.supportPoint(tfOther, -n)
                val sep = (supOther - closestTri).dot(n)
                val approxRadius = otherExt.length()
                if (sep < 0f && -sep < approxRadius * 1.5f && -sep > bestDepth) {
                    bestDepth = -sep
                    bestNormal = n
                    bestMeshPt = closestTri
                    bestOtherPt = supOther
                }
            }
            i += 3
        }
        if (bestDepth <= 0f) return null
        return if (meshIsA) {
            makeSolverResult(colA, colB, bestNormal, listOf(Triple(bestMeshPt, bestOtherPt, bestDepth)))
        } else {
            makeSolverResult(colA, colB, -bestNormal, listOf(Triple(bestOtherPt, bestMeshPt, bestDepth)))
        }
    }

    private fun collideConvexGjkEpa(
        colA: Collider3D, sA: ColliderShape3D, tfA: Transform3D,
        colB: Collider3D, sB: ColliderShape3D, tfB: Transform3D
    ): Pair<ContactManifold3D, ActiveManifoldSolver3D>? {
        data class SupportVert(val p: Vec3, val supA: Vec3, val supB: Vec3)

        fun support(dir: Vec3): SupportVert {
            val n = if (dir.lengthSq() > 1e-12f) dir.normalized() else Vec3.UNIT_X
            val supA = sA.supportPoint(tfA, n)
            val supB = sB.supportPoint(tfB, -n)
            return SupportVert(supA - supB, supA, supB)
        }

        val simplex = mutableListOf<SupportVert>()
        var dir = tfB.position - tfA.position
        if (dir.lengthSq() < 1e-10f) dir = Vec3.UNIT_X
        simplex.add(support(dir))
        dir = -simplex[0].p

        var hit = false
        for (iter in 0 until 32) {
            if (dir.lengthSq() < 1e-12f) {
                hit = true
                break
            }
            val a = support(dir)
            if (a.p.dot(dir) < 0f) return null
            simplex.add(a)

            // Process simplex (2, 3, or 4 vertices)
            when (simplex.size) {
                2 -> {
                    val b = simplex[0]
                    val ab = b.p - a.p
                    val ao = -a.p
                    dir = ab.cross(ao).cross(ab)
                    if (dir.lengthSq() < 1e-10f) {
                        dir = Vec3(-ab.y, ab.x, 0f)
                        if (dir.lengthSq() < 1e-10f) dir = Vec3(0f, -ab.z, ab.y)
                    }
                }
                3 -> {
                    val c = simplex[0]
                    val b = simplex[1]
                    val ab = b.p - a.p
                    val ac = c.p - a.p
                    val ao = -a.p
                    val abc = ab.cross(ac)
                    if (abc.cross(ac).dot(ao) > 0f) {
                        simplex.clear()
                        simplex.add(c)
                        simplex.add(a)
                        dir = ac.cross(ao).cross(ac)
                    } else if (ab.cross(abc).dot(ao) > 0f) {
                        simplex.clear()
                        simplex.add(b)
                        simplex.add(a)
                        dir = ab.cross(ao).cross(ab)
                    } else {
                        if (abc.dot(ao) > 0f) {
                            dir = abc
                        } else {
                            simplex[0] = b
                            simplex[1] = c
                            dir = -abc
                        }
                    }
                }
                4 -> {
                    val d = simplex[0]
                    val c = simplex[1]
                    val b = simplex[2]
                    val ab = b.p - a.p
                    val ac = c.p - a.p
                    val ad = d.p - a.p
                    val ao = -a.p
                    val abc = ab.cross(ac)
                    val acd = ac.cross(ad)
                    val adb = ad.cross(ab)
                    when {
                        abc.dot(ao) > 0f -> {
                            simplex.clear(); simplex.add(c); simplex.add(b); simplex.add(a); dir = abc
                        }
                        acd.dot(ao) > 0f -> {
                            simplex.clear(); simplex.add(d); simplex.add(c); simplex.add(a); dir = acd
                        }
                        adb.dot(ao) > 0f -> {
                            simplex.clear(); simplex.add(b); simplex.add(d); simplex.add(a); dir = adb
                        }
                        else -> {
                            hit = true
                        }
                    }
                }
            }
            if (hit) break
        }
        if (!hit) return null

        // If simplex has < 4 vertices, inflate to a tetrahedron for EPA
        while (simplex.size < 4) {
            val probe = when (simplex.size) {
                1 -> Vec3.UNIT_Y
                2 -> (simplex[1].p - simplex[0].p).cross(Vec3.UNIT_Y).let {
                    if (it.lengthSq() > 1e-8f) it else Vec3.UNIT_Z
                }
                else -> (simplex[1].p - simplex[0].p).cross(simplex[2].p - simplex[0].p)
            }
            simplex.add(support(probe))
        }

        // EPA polytope expansion
        data class Face(val i0: Int, val i1: Int, val i2: Int, val normal: Vec3, val dist: Float)

        val verts = simplex.toMutableList()
        fun makeFace(i0: Int, i1: Int, i2: Int): Face {
            val v0 = verts[i0].p
            val v1 = verts[i1].p
            val v2 = verts[i2].p
            var n = (v1 - v0).cross(v2 - v0)
            val len = n.length()
            n = if (len > 1e-8f) n / len else Vec3.UNIT_Y
            var d = n.dot(v0)
            if (d < 0f) {
                n = -n
                d = -d
                return Face(i0, i2, i1, n, d)
            }
            return Face(i0, i1, i2, n, d)
        }

        val faces = mutableListOf(
            makeFace(0, 1, 2),
            makeFace(0, 2, 3),
            makeFace(0, 3, 1),
            makeFace(1, 3, 2)
        )

        var bestFace = faces[0]
        for (iter in 0 until 24) {
            bestFace = faces.minByOrNull { it.dist } ?: break
            val newVert = support(bestFace.normal)
            val newDist = bestFace.normal.dot(newVert.p)
            if (newDist - bestFace.dist < 1e-4f) break

            val newIdx = verts.size
            verts.add(newVert)
            val visible = faces.filter { it.normal.dot(newVert.p - verts[it.i0].p) > 0f }
            if (visible.isEmpty()) break

            val edgeCounts = mutableMapOf<Pair<Int, Int>, Int>()
            for (f in visible) {
                val e0 = f.i0 to f.i1
                val e1 = f.i1 to f.i2
                val e2 = f.i2 to f.i0
                for ((a, b) in arrayOf(e0, e1, e2)) {
                    val rev = b to a
                    if (edgeCounts.containsKey(rev)) {
                        edgeCounts.remove(rev)
                    } else {
                        edgeCounts[a to b] = 1
                    }
                }
            }
            faces.removeAll(visible.toSet())
            for ((a, b) in edgeCounts.keys) {
                faces.add(makeFace(a, b, newIdx))
            }
            if (faces.isEmpty()) break
        }

        val normal = bestFace.normal.normalized()
        val depth = max(0f, bestFace.dist)
        val ptA = sA.supportPoint(tfA, normal)
        val ptB = sB.supportPoint(tfB, -normal)
        return makeSolverResult(colA, colB, normal, listOf(Triple(ptA, ptB, depth)))
    }

    private fun closestPointsBetweenSegments(
        p0: Vec3, p1: Vec3,
        q0: Vec3, q1: Vec3
    ): Pair<Vec3, Vec3> {
        val d1 = p1 - p0
        val d2 = q1 - q0
        val r = p0 - q0
        val a = d1.dot(d1)
        val e = d2.dot(d2)
        val f = d2.dot(r)
        var s: Float
        var t: Float
        if (a <= 1e-8f && e <= 1e-8f) {
            return p0 to q0
        }
        if (a <= 1e-8f) {
            s = 0f
            t = (f / e).coerceIn(0f, 1f)
        } else {
            val c = d1.dot(r)
            if (e <= 1e-8f) {
                t = 0f
                s = (-c / a).coerceIn(0f, 1f)
            } else {
                val b = d1.dot(d2)
                val denom = a * e - b * b
                s = if (denom != 0f) ((b * f - c * e) / denom).coerceIn(0f, 1f) else 0f
                t = (b * s + f) / e
                if (t < 0f) {
                    t = 0f
                    s = (-c / a).coerceIn(0f, 1f)
                } else if (t > 1f) {
                    t = 1f
                    s = ((b - c) / a).coerceIn(0f, 1f)
                }
            }
        }
        return (p0 + d1 * s) to (q0 + d2 * t)
    }

    private fun closestPointOnTriangle(p: Vec3, a: Vec3, b: Vec3, c: Vec3): Vec3 {
        val ab = b - a
        val ac = c - a
        val ap = p - a
        val d1 = ab.dot(ap)
        val d2 = ac.dot(ap)
        if (d1 <= 0f && d2 <= 0f) return a
        val bp = p - b
        val d3 = ab.dot(bp)
        val d4 = ac.dot(bp)
        if (d3 >= 0f && d4 <= d3) return b
        val vc = d1 * d4 - d3 * d2
        if (vc <= 0f && d1 >= 0f && d3 <= 0f) return a + ab * (d1 / (d1 - d3))
        val cp = p - c
        val d5 = ab.dot(cp)
        val d6 = ac.dot(cp)
        if (d6 >= 0f && d5 <= d6) return c
        val vb = d5 * d2 - d1 * d6
        if (vb <= 0f && d2 >= 0f && d6 <= 0f) return a + ac * (d2 / (d2 - d6))
        val va = d3 * d6 - d5 * d4
        if (va <= 0f && (d4 - d3) >= 0f && (d5 - d6) >= 0f) {
            val w = (d4 - d3) / ((d4 - d3) + (d5 - d6))
            return b + (c - b) * w
        }
        val denom = 1f / (va + vb + vc)
        val v = vb * denom
        val w = vc * denom
        return a + ab * v + ac * w
    }

    private fun applyWorldInvInertia(body: RigidBody3D, worldVec: Vec3): Vec3 {
        if (body.type != BodyType3D.DYNAMIC) return Vec3()
        val q = body.transform.rotation
        val local = q.inverseRotateVec3(worldVec)
        val scaled = Vec3(
            if (body.lockRotationsX) 0f else local.x * body.invPrincipalInertia.x,
            if (body.lockRotationsY) 0f else local.y * body.invPrincipalInertia.y,
            if (body.lockRotationsZ) 0f else local.z * body.invPrincipalInertia.z
        )
        return q.rotateVec3(scaled)
    }

    private fun applyBodyLinearDelta(body: RigidBody3D, delta: Vec3) {
        if (body.type != BodyType3D.DYNAMIC) return
        if (!body.lockTranslationsX) body.linearVelocity.x += delta.x * body.invMass
        if (!body.lockTranslationsY) body.linearVelocity.y += delta.y * body.invMass
        if (!body.lockTranslationsZ) body.linearVelocity.z += delta.z * body.invMass
    }

    private fun applyBodyAngularDelta(body: RigidBody3D, worldTorqueImpulse: Vec3) {
        if (body.type != BodyType3D.DYNAMIC) return
        val dw = applyWorldInvInertia(body, worldTorqueImpulse)
        if (!body.lockRotationsX) body.angularVelocity.x += dw.x
        if (!body.lockRotationsY) body.angularVelocity.y += dw.y
        if (!body.lockRotationsZ) body.angularVelocity.z += dw.z
    }

    private fun solveManifoldVelocity(solver: ActiveManifoldSolver3D) {
        val manifold = solver.manifold
        val bodyA = manifold.colliderA.body
        val bodyB = manifold.colliderB.body
        val invMA = bodyA.invMass
        val invMB = bodyB.invMass
        if (invMA + invMB <= 0f &&
            bodyA.invPrincipalInertia.lengthSq() + bodyB.invPrincipalInertia.lengthSq() <= 0f
        ) return

        val n = manifold.normal
        val t1 = solver.t1
        val t2 = solver.t2
        val restitution = max(manifold.colliderA.restitution, manifold.colliderB.restitution)
        val friction = sqrt(manifold.colliderA.friction * manifold.colliderB.friction)

        for (idx in solver.points.indices) {
            val cp = solver.points[idx]
            val rA = cp.worldPoint - bodyA.transform.position
            val rB = cp.worldPoint - bodyB.transform.position

            val vA = bodyA.linearVelocity + bodyA.angularVelocity.cross(rA)
            val vB = bodyB.linearVelocity + bodyB.angularVelocity.cross(rB)
            val relVel = vB - vA
            val vn = relVel.dot(n)

            val rnA = rA.cross(n)
            val rnB = rB.cross(n)
            val angA = rnA.dot(applyWorldInvInertia(bodyA, rnA))
            val angB = rnB.dot(applyWorldInvInertia(bodyB, rnB))
            val kN = invMA + invMB + angA + angB
            val massN = if (kN > 1e-8f) 1f / kN else 0f

            val bounceBias = if (vn < -0.5f) -restitution * vn else 0f
            val dJn = massN * (-vn + bounceBias)
            val newJn = max(0f, cp.normalImpulse + dJn)
            val deltaJn = newJn - cp.normalImpulse
            cp.normalImpulse = newJn

            val pN = n * deltaJn
            applyBodyLinearDelta(bodyA, -pN)
            applyBodyAngularDelta(bodyA, -rA.cross(pN))
            applyBodyLinearDelta(bodyB, pN)
            applyBodyAngularDelta(bodyB, rB.cross(pN))

            // 2-axis Coulomb friction cone
            val tvA = bodyA.linearVelocity + bodyA.angularVelocity.cross(rA)
            val tvB = bodyB.linearVelocity + bodyB.angularVelocity.cross(rB)
            val trv = tvB - tvA

            val rt1A = rA.cross(t1); val rt1B = rB.cross(t1)
            val kT1 = invMA + invMB + rt1A.dot(applyWorldInvInertia(bodyA, rt1A)) + rt1B.dot(applyWorldInvInertia(bodyB, rt1B))
            val rt2A = rA.cross(t2); val rt2B = rB.cross(t2)
            val kT2 = invMA + invMB + rt2A.dot(applyWorldInvInertia(bodyA, rt2A)) + rt2B.dot(applyWorldInvInertia(bodyB, rt2B))

            val dJt1 = if (kT1 > 1e-8f) -trv.dot(t1) / kT1 else 0f
            val dJt2 = if (kT2 > 1e-8f) -trv.dot(t2) / kT2 else 0f

            var newJt1 = cp.tangentImpulse1 + dJt1
            var newJt2 = cp.tangentImpulse2 + dJt2
            val maxJt = friction * newJn
            val magSq = newJt1 * newJt1 + newJt2 * newJt2
            if (magSq > maxJt * maxJt && magSq > 1e-12f) {
                val scale = maxJt / sqrt(magSq)
                newJt1 *= scale
                newJt2 *= scale
            }
            val deltaJt1 = newJt1 - cp.tangentImpulse1
            val deltaJt2 = newJt2 - cp.tangentImpulse2
            cp.tangentImpulse1 = newJt1
            cp.tangentImpulse2 = newJt2

            val pF = t1 * deltaJt1 + t2 * deltaJt2
            applyBodyLinearDelta(bodyA, -pF)
            applyBodyAngularDelta(bodyA, -rA.cross(pF))
            applyBodyLinearDelta(bodyB, pF)
            applyBodyAngularDelta(bodyB, rB.cross(pF))

            if (idx < manifold.points.size) {
                manifold.points[idx].normalImpulse = cp.normalImpulse
                manifold.points[idx].tangentImpulse1 = cp.tangentImpulse1
                manifold.points[idx].tangentImpulse2 = cp.tangentImpulse2
            }
        }
    }

    private fun solveManifoldPosition(solver: ActiveManifoldSolver3D) {
        val manifold = solver.manifold
        val bodyA = manifold.colliderA.body
        val bodyB = manifold.colliderB.body
        val invMA = bodyA.invMass
        val invMB = bodyB.invMass
        if (invMA + invMB <= 0f &&
            bodyA.invPrincipalInertia.lengthSq() + bodyB.invPrincipalInertia.lengthSq() <= 0f
        ) return

        val n = manifold.normal
        val slop = 0.005f
        val percent = 0.35f

        for (cp in solver.points) {
            val wA = bodyA.transform.transformPoint(cp.localAnchorA)
            val wB = bodyB.transform.transformPoint(cp.localAnchorB)
            val sep = (wB - wA).dot(n)
            val c = (percent * (sep + slop)).coerceIn(-0.2f, 0f)
            if (c >= 0f) continue

            val rA = wA - bodyA.transform.position
            val rB = wB - bodyB.transform.position
            val rnA = rA.cross(n)
            val rnB = rB.cross(n)
            val k = invMA + invMB + rnA.dot(applyWorldInvInertia(bodyA, rnA)) + rnB.dot(applyWorldInvInertia(bodyB, rnB))
            if (k <= 1e-8f) continue

            val imp = -c / k
            val p = n * imp

            if (bodyA.type == BodyType3D.DYNAMIC) {
                if (!bodyA.lockTranslationsX) bodyA.transform.position.x -= p.x * invMA
                if (!bodyA.lockTranslationsY) bodyA.transform.position.y -= p.y * invMA
                if (!bodyA.lockTranslationsZ) bodyA.transform.position.z -= p.z * invMA
                val dThetaA = applyWorldInvInertia(bodyA, -rA.cross(p))
                bodyA.transform.rotation.integrateAngularVelocity(dThetaA, 1f)
            }
            if (bodyB.type == BodyType3D.DYNAMIC) {
                if (!bodyB.lockTranslationsX) bodyB.transform.position.x += p.x * invMB
                if (!bodyB.lockTranslationsY) bodyB.transform.position.y += p.y * invMB
                if (!bodyB.lockTranslationsZ) bodyB.transform.position.z += p.z * invMB
                val dThetaB = applyWorldInvInertia(bodyB, rB.cross(p))
                bodyB.transform.rotation.integrateAngularVelocity(dThetaB, 1f)
            }
        }
    }
}

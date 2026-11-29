package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.ext.gpu.GpuExecutionMode
import com.nexustools.genericui.ext.threejs.core.Object3D
import kotlin.math.abs
import kotlin.math.min

/**
 * 3D Physics World managing rigid bodies, colliders, broadphase/narrowphase collision manifolds,
 * sequential impulse constraints, raycasting, automatic Three.js [Object3D] synchronization,
 * and hardware Vulkan compute acceleration.
 */
class World3D(
    val gravity: Vec3 = Vec3(0f, -9.81f, 0f),
    val config: World3DConfig = World3DConfig()
) {
    private var nextBodyId = 1
    private val _bodies = mutableListOf<RigidBody3D>()
    val bodies: List<RigidBody3D> get() = _bodies

    private val _joints = mutableListOf<Joint3D>()
    val joints: List<Joint3D> get() = _joints

    private val _manifolds = mutableListOf<ContactManifold3D>()
    val contactManifolds: List<ContactManifold3D> get() = _manifolds

    private val previousCollisionPairs = mutableSetOf<Pair<Collider3D, Collider3D>>()
    var collisionListener: CollisionEventListener3D? = null

    var velocityIterations: Int = 8
    var positionIterations: Int = 3

    private val cpuHelper = CpuBox3DBackend()
    private val solverBackend: Physics3DSolverBackend = if (config.enableVulkan) {
        VulkanComputeBox3DBackend(config)
    } else {
        cpuHelper
    }

    /**
     * Active solver execution mode (`HARDWARE` when Vulkan compute pipelines compiled on a hardware
     * GPU adapter, or `SOFTWARE` for CPU / forced-software fallback).
     */
    val activeSolverExecutionMode: GpuExecutionMode
        get() = solverBackend.executionMode

    internal fun internalManifoldsMutable(): MutableList<ContactManifold3D> = _manifolds
    internal fun internalPreviousCollisionPairsMutable(): MutableSet<Pair<Collider3D, Collider3D>> = previousCollisionPairs

    fun createRigidBody(desc: RigidBodyDesc3D, boundObject3D: Object3D? = null): RigidBody3D {
        val body = RigidBody3D(nextBodyId++, desc)
        if (boundObject3D != null) {
            body.boundObject3D = boundObject3D
            body.syncToThreeObject3D(boundObject3D)
        }
        _bodies.add(body)
        return body
    }

    fun removeRigidBody(body: RigidBody3D) {
        _bodies.remove(body)
        _joints.removeAll { it.bodyA === body || it.bodyB === body }
    }

    fun addJoint(joint: Joint3D): Joint3D {
        _joints.add(joint)
        return joint
    }

    fun removeJoint(joint: Joint3D) {
        _joints.remove(joint)
    }

    /**
     * Advances the 3D physics world by [dtSeconds] and synchronizes all bound Three.js [Object3D] instances.
     */
    fun step(dtSeconds: Float) {
        solverBackend.step(this, dtSeconds)
    }

    internal fun computeManifold(colA: Collider3D, colB: Collider3D): ContactManifold3D? =
        cpuHelper.computeManifold(colA, colB)

    /**
     * Casts a [Ray3D] through the 3D world and returns the closest [RaycastHit3D] if any collider is hit.
     */
    fun raycastClosest(ray: Ray3D): RaycastHit3D? {
        var bestHit: RaycastHit3D? = null
        val dir = ray.direction.normalized()
        for (b in _bodies) {
            for (c in b.colliders) {
                val aabb = c.computeWorldAABB()
                val hit = intersectRayAABB(ray.origin, dir, ray.maxDistance, aabb, c) ?: continue
                if (bestHit == null || hit.distance < bestHit.distance) {
                    bestHit = hit
                }
            }
        }
        return bestHit
    }

    private fun intersectRayAABB(
        origin: Vec3,
        dir: Vec3,
        maxDist: Float,
        aabb: AABB3D,
        collider: Collider3D
    ): RaycastHit3D? {
        var tMin = 0f
        var tMax = maxDist
        var normal = Vec3(0f, 1f, 0f)

        val axes = arrayOf(
            Triple(origin.x, dir.x, Pair(aabb.min.x, aabb.max.x)),
            Triple(origin.y, dir.y, Pair(aabb.min.y, aabb.max.y)),
            Triple(origin.z, dir.z, Pair(aabb.min.z, aabb.max.z))
        )

        for (axisIdx in 0..2) {
            val (o, d, bounds) = axes[axisIdx]
            if (abs(d) < 1e-6f) {
                if (o < bounds.first || o > bounds.second) return null
            } else {
                val invD = 1f / d
                var t1 = (bounds.first - o) * invD
                var t2 = (bounds.second - o) * invD
                var sign = -1f
                if (t1 > t2) {
                    val tmp = t1; t1 = t2; t2 = tmp
                    sign = 1f
                }
                if (t1 > tMin) {
                    tMin = t1
                    normal = when (axisIdx) {
                        0 -> Vec3(sign, 0f, 0f)
                        1 -> Vec3(0f, sign, 0f)
                        else -> Vec3(0f, 0f, sign)
                    }
                }
                tMax = min(tMax, t2)
                if (tMin > tMax) return null
            }
        }
        return RaycastHit3D(
            collider = collider,
            point = origin + dir * tMin,
            normal = normal,
            distance = tMin
        )
    }

    /**
     * Releases any underlying Vulkan compute buffers and pipelines held by this world.
     */
    fun dispose() {
        solverBackend.dispose()
    }
}

package com.nexustools.genericui.ext.box3d

import com.nexustools.genericui.style.color.RgbaColor

/**
 * Pure-math, renderer-agnostic 3D physics debug drawing contract for [World3D].
 *
 * Traverses colliders, AABBs, joints, and contact manifolds via [renderWorld] and provides a
 * generic frame-loop callback via [createFrameStepCallback], without depending on
 * `:extensions:graphics:canvas3d` or `:extensions:graphics:threejs`.
 */
interface PhysicsDebugDraw3D {
    var showColliders: Boolean
    var showAABBs: Boolean
    var showJoints: Boolean
    var showContacts: Boolean

    val dynamicBodyColor: RgbaColor
        get() = RgbaColor(0x4a, 0xde, 0x80, 255)
    val staticBodyColor: RgbaColor
        get() = RgbaColor(0x60, 0xa5, 0xfa, 255)
    val sleepingBodyColor: RgbaColor
        get() = RgbaColor(0x94, 0xa3, 0xb8, 255)
    val aabbColor: RgbaColor
        get() = RgbaColor(0xfa, 0xcc, 0x15, 255)
    val jointColor: RgbaColor
        get() = RgbaColor(0xfa, 0xcc, 0x15, 255)
    val contactColor: RgbaColor
        get() = RgbaColor(0xfa, 0xcc, 0x15, 255)

    fun beginDebugFrame() {}

    fun endDebugFrame() {}

    fun drawColliderShape(collider: Collider3D, worldTransform: Transform3D, color: RgbaColor)

    fun drawLine(start: Vec3, end: Vec3, color: RgbaColor)

    fun drawAabb(aabb: AABB3D, color: RgbaColor) {
        val min = aabb.min
        val max = aabb.max
        val c000 = Vec3(min.x, min.y, min.z)
        val c100 = Vec3(max.x, min.y, min.z)
        val c010 = Vec3(min.x, max.y, min.z)
        val c110 = Vec3(max.x, max.y, min.z)
        val c001 = Vec3(min.x, min.y, max.z)
        val c101 = Vec3(max.x, min.y, max.z)
        val c011 = Vec3(min.x, max.y, max.z)
        val c111 = Vec3(max.x, max.y, max.z)

        drawLine(c000, c100, color)
        drawLine(c100, c110, color)
        drawLine(c110, c010, color)
        drawLine(c010, c000, color)
        drawLine(c001, c101, color)
        drawLine(c101, c111, color)
        drawLine(c111, c011, color)
        drawLine(c011, c001, color)
        drawLine(c000, c001, color)
        drawLine(c100, c101, color)
        drawLine(c110, c111, color)
        drawLine(c010, c011, color)
    }

    /**
     * Traverses [world] and emits debug wireframe primitives for all enabled layers.
     */
    fun renderWorld(world: World3D) {
        beginDebugFrame()
        try {
            if (showColliders) {
                for (body in world.bodies) {
                    val color = when {
                        body.type == BodyType3D.STATIC -> staticBodyColor
                        !body.isAwake -> sleepingBodyColor
                        else -> dynamicBodyColor
                    }
                    for (collider in body.colliders) {
                        drawColliderShape(collider, collider.worldTransform(), color)
                    }
                }
            }
            if (showAABBs) {
                for (body in world.bodies) {
                    for (collider in body.colliders) {
                        drawAabb(collider.computeWorldAABB(), aabbColor)
                    }
                }
            }
            if (showJoints) {
                for (joint in world.joints) {
                    drawLine(joint.worldAnchorA, joint.worldAnchorB, jointColor)
                }
            }
            if (showContacts) {
                for (manifold in world.contactManifolds) {
                    val n = manifold.normal
                    for (pt in manifold.points) {
                        drawLine(pt.midpoint, pt.midpoint + n * 0.35f, contactColor)
                    }
                }
            }
        } finally {
            endDebugFrame()
        }
    }

    /**
     * Builds a generic frame-loop callback `(deltaSeconds) -> Unit` that steps [world]
     * (clamped to `[0, maxDeltaSeconds]`), invokes [renderWorld], and runs optional [onFrameStep].
     */
    fun createFrameStepCallback(
        world: World3D,
        maxDeltaSeconds: Float = 0.05f,
        onFrameStep: ((Float) -> Unit)? = null
    ): (Float) -> Unit = { deltaSeconds ->
        val dtSec = deltaSeconds.coerceIn(0f, maxDeltaSeconds)
        if (dtSec > 0f) {
            world.step(dtSec)
        }
        renderWorld(world)
        onFrameStep?.invoke(dtSec)
    }
}

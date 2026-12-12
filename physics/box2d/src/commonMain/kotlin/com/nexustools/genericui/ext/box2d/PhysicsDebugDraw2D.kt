package com.nexustools.genericui.ext.box2d

import com.nexustools.genericui.style.color.RgbaColor

/**
 * Pure-math, renderer-agnostic 2D physics debug drawing contract for [World2D].
 *
 * Performs world-space traversal across bodies, fixtures, AABBs, joints, active contacts,
 * and center-of-mass axes via [renderWorld] and provides a generic frame-loop step callback via
 * [createFrameStepCallback], without depending on `:extensions:graphics:canvas2d` or `:canvas3d`.
 */
interface PhysicsDebugDraw2D {
    var pixelsPerMeter: Float
    var offsetX: Float
    var offsetY: Float
    var flipY: Boolean

    var drawShapes: Boolean
    var drawJoints: Boolean
    var drawAABBs: Boolean
    var drawContacts: Boolean
    var drawCenterOfMass: Boolean

    val staticBodyColor: RgbaColor
        get() = RgbaColor(120, 220, 120, 255)
    val kinematicBodyColor: RgbaColor
        get() = RgbaColor(120, 120, 240, 255)
    val dynamicBodyColor: RgbaColor
        get() = RgbaColor(240, 180, 100, 255)
    val sleepingBodyColor: RgbaColor
        get() = RgbaColor(150, 150, 150, 200)
    val aabbColor: RgbaColor
        get() = RgbaColor(220, 80, 220, 180)
    val jointColor: RgbaColor
        get() = RgbaColor(80, 200, 220, 255)
    val contactColor: RgbaColor
        get() = RgbaColor(255, 60, 60, 255)

    fun worldToScreenX(wx: Float): Float = offsetX + wx * pixelsPerMeter

    fun worldToScreenY(wy: Float): Float =
        if (flipY) offsetY - wy * pixelsPerMeter else offsetY + wy * pixelsPerMeter

    fun drawPolygon(vertices: List<Vec2>, color: RgbaColor)

    fun drawSolidPolygon(vertices: List<Vec2>, fillColor: RgbaColor, strokeColor: RgbaColor)

    fun drawCircle(center: Vec2, radius: Float, color: RgbaColor)

    fun drawSolidCircle(
        center: Vec2,
        radius: Float,
        axisPoint: Vec2,
        fillColor: RgbaColor,
        strokeColor: RgbaColor
    )

    fun drawSegment(p1: Vec2, p2: Vec2, color: RgbaColor)

    fun drawPoint(point: Vec2, sizePx: Float, color: RgbaColor)

    /**
     * Traverses [world] and emits primitive debug draw calls for all enabled layers.
     */
    fun renderWorld(world: World2D) {
        if (drawShapes) {
            for (body in world.bodies) {
                val color = when {
                    !body.isAwake -> sleepingBodyColor
                    body.type == BodyType2D.STATIC -> staticBodyColor
                    body.type == BodyType2D.KINEMATIC -> kinematicBodyColor
                    else -> dynamicBodyColor
                }
                val fill = RgbaColor(color.r, color.g, color.b, 50)
                for (fixture in body.fixtures) {
                    emitFixtureShape(body.transform, fixture.shape, fill, color)
                }
            }
        }

        if (drawAABBs) {
            for (body in world.bodies) {
                for (fixture in body.fixtures) {
                    val aabb = fixture.computeAABB()
                    val corners = listOf(
                        Vec2(aabb.lowerBound.x, aabb.lowerBound.y),
                        Vec2(aabb.upperBound.x, aabb.lowerBound.y),
                        Vec2(aabb.upperBound.x, aabb.upperBound.y),
                        Vec2(aabb.lowerBound.x, aabb.upperBound.y)
                    )
                    drawPolygon(corners, aabbColor)
                }
            }
        }

        if (drawJoints) {
            for (joint in world.joints) {
                drawSegment(joint.getAnchorA(), joint.getAnchorB(), jointColor)
            }
        }

        if (drawContacts) {
            for (contact in world.contacts) {
                if (!contact.isTouching) continue
                for (pt in contact.manifold.points) {
                    drawPoint(pt, 5f, contactColor)
                }
            }
        }

        if (drawCenterOfMass) {
            val xColor = RgbaColor(255, 80, 80, 255)
            val yColor = RgbaColor(80, 255, 80, 255)
            for (body in world.bodies) {
                val pos = body.position
                drawSegment(pos, body.getWorldPoint(Vec2(0.3f, 0f)), xColor)
                drawSegment(pos, body.getWorldPoint(Vec2(0f, 0.3f)), yColor)
            }
        }
    }

    /**
     * Builds a generic frame-loop callback `(deltaSeconds) -> Unit` that steps [world]
     * (clamped to `[0, maxDeltaSeconds]`), invokes [renderWorld], and runs optional [onFrameStep].
     */
    fun createFrameStepCallback(
        world: World2D,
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

    private fun emitFixtureShape(
        xf: Transform2D,
        shape: Shape2D,
        fillColor: RgbaColor,
        strokeColor: RgbaColor
    ) {
        when (shape) {
            is CircleShape2D -> {
                val center = xf.mul(shape.localPosition)
                val axisPoint = xf.mul(Vec2(shape.localPosition.x + shape.radius, shape.localPosition.y))
                drawSolidCircle(center, shape.radius, axisPoint, fillColor, strokeColor)
            }
            is PolygonShape2D -> {
                if (shape.vertices.isEmpty()) return
                drawSolidPolygon(shape.vertices.map { xf.mul(it) }, fillColor, strokeColor)
            }
            is EdgeShape2D -> {
                drawSegment(xf.mul(shape.vertex1), xf.mul(shape.vertex2), strokeColor)
            }
            is ChainShape2D -> {
                val verts = shape.vertices
                if (verts.size < 2) return
                for (i in 1 until verts.size) {
                    drawSegment(xf.mul(verts[i - 1]), xf.mul(verts[i]), strokeColor)
                }
                if (shape.isLoop) {
                    drawSegment(xf.mul(verts.last()), xf.mul(verts.first()), strokeColor)
                }
            }
        }
    }
}

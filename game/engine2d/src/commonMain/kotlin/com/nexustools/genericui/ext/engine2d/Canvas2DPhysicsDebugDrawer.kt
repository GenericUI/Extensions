package com.nexustools.genericui.ext.engine2d

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.component.media.VBlankSubscription
import com.nexustools.genericui.ext.box2d.PhysicsDebugDraw2D
import com.nexustools.genericui.ext.box2d.Vec2
import com.nexustools.genericui.ext.box2d.World2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.style.color.RgbaColor
import kotlin.math.PI

/**
 * 2D physics debug drawer implementing [PhysicsDebugDraw2D] on top of [Canvas2D] and
 * [ImageBuffer2DContext] for rendering bodies, fixtures, AABBs, joints, center-of-mass axes,
 * and active contact points.
 */
class Canvas2DPhysicsDebugDrawer(
    override var pixelsPerMeter: Float = 50f,
    override var offsetX: Float = 400f,
    override var offsetY: Float = 300f,
    override var flipY: Boolean = true
) : PhysicsDebugDraw2D {
    override var drawShapes: Boolean = true
    override var drawJoints: Boolean = true
    override var drawAABBs: Boolean = false
    override var drawContacts: Boolean = true
    override var drawCenterOfMass: Boolean = false

    private var activeContext: ImageBuffer2DContext? = null
    private var vblankSubscription: VBlankSubscription? = null

    /**
     * Binds [world] to a [Canvas2D], stepping physics by `deltaMs` and drawing the debug overlay
     * on each VBlank frame.
     */
    fun bindToCanvas2D(
        world: World2D,
        canvas: Canvas2D = Canvas2D(),
        clearBackground: Boolean = true
    ): VBlankSubscription {
        vblankSubscription?.dispose()
        val sub = canvas.registerVBlankRender { ctx, deltaMs, _, _ ->
            if (clearBackground) {
                ctx.clearRect(0f, 0f, ctx.width.toFloat(), ctx.height.toFloat())
            }
            val onFrameStep = createFrameStepCallback(world)
            activeContext = ctx
            try {
                onFrameStep((deltaMs / 1000.0).toFloat())
            } finally {
                activeContext = null
            }
        }
        vblankSubscription = sub
        return sub
    }

    /**
     * Renders all enabled debug layers of [world] onto [ctx].
     */
    fun drawWorld(world: World2D, ctx: ImageBuffer2DContext) {
        activeContext = ctx
        try {
            renderWorld(world)
        } finally {
            activeContext = null
        }
    }

    override fun drawPolygon(vertices: List<Vec2>, color: RgbaColor) {
        val ctx = activeContext ?: return
        if (vertices.isEmpty()) return
        ctx.setStrokeColor(color)
        ctx.setLineWidth(1f)
        ctx.beginPath()
        ctx.moveTo(worldToScreenX(vertices[0].x), worldToScreenY(vertices[0].y))
        for (i in 1 until vertices.size) {
            ctx.lineTo(worldToScreenX(vertices[i].x), worldToScreenY(vertices[i].y))
        }
        ctx.closePath()
        ctx.stroke()
    }

    override fun drawSolidPolygon(vertices: List<Vec2>, fillColor: RgbaColor, strokeColor: RgbaColor) {
        val ctx = activeContext ?: return
        if (vertices.isEmpty()) return
        ctx.setStrokeColor(strokeColor)
        ctx.setFillColor(fillColor)
        ctx.setLineWidth(1.5f)
        ctx.beginPath()
        ctx.moveTo(worldToScreenX(vertices[0].x), worldToScreenY(vertices[0].y))
        for (i in 1 until vertices.size) {
            ctx.lineTo(worldToScreenX(vertices[i].x), worldToScreenY(vertices[i].y))
        }
        ctx.closePath()
        ctx.fill()
        ctx.stroke()
    }

    override fun drawCircle(center: Vec2, radius: Float, color: RgbaColor) {
        val ctx = activeContext ?: return
        val sx = worldToScreenX(center.x)
        val sy = worldToScreenY(center.y)
        val sr = radius * pixelsPerMeter
        ctx.setStrokeColor(color)
        ctx.setLineWidth(1.5f)
        ctx.beginPath()
        ctx.arc(sx, sy, sr, 0f, (PI * 2.0).toFloat(), false)
        ctx.stroke()
    }

    override fun drawSolidCircle(
        center: Vec2,
        radius: Float,
        axisPoint: Vec2,
        fillColor: RgbaColor,
        strokeColor: RgbaColor
    ) {
        val ctx = activeContext ?: return
        val sx = worldToScreenX(center.x)
        val sy = worldToScreenY(center.y)
        val sr = radius * pixelsPerMeter
        ctx.setStrokeColor(strokeColor)
        ctx.setFillColor(fillColor)
        ctx.setLineWidth(1.5f)
        ctx.beginPath()
        ctx.arc(sx, sy, sr, 0f, (PI * 2.0).toFloat(), false)
        ctx.fill()
        ctx.stroke()

        ctx.beginPath()
        ctx.moveTo(sx, sy)
        ctx.lineTo(worldToScreenX(axisPoint.x), worldToScreenY(axisPoint.y))
        ctx.stroke()
    }

    override fun drawSegment(p1: Vec2, p2: Vec2, color: RgbaColor) {
        val ctx = activeContext ?: return
        ctx.setStrokeColor(color)
        ctx.setLineWidth(1.5f)
        ctx.beginPath()
        ctx.moveTo(worldToScreenX(p1.x), worldToScreenY(p1.y))
        ctx.lineTo(worldToScreenX(p2.x), worldToScreenY(p2.y))
        ctx.stroke()
    }

    override fun drawPoint(point: Vec2, sizePx: Float, color: RgbaColor) {
        val ctx = activeContext ?: return
        val half = sizePx * 0.5f
        ctx.setFillColor(color)
        ctx.fillRect(worldToScreenX(point.x) - half, worldToScreenY(point.y) - half, sizePx, sizePx)
    }
}

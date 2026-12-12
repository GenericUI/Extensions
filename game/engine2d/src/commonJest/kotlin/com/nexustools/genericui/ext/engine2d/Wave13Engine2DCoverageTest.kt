package com.nexustools.genericui.ext.engine2d

import com.nexustools.genericui.ext.box2d.BodyDef2D
import com.nexustools.genericui.ext.box2d.BodyType2D
import com.nexustools.genericui.ext.box2d.CircleShape2D
import com.nexustools.genericui.ext.box2d.Vec2
import com.nexustools.genericui.ext.box2d.World2D
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave13Engine2DCoverageSuite: JestSuiteNode = jestSuite("Wave13Engine2DCoverageTest") {

    it("covers Canvas2DPhysicsDebugDrawer default canvas, drawPolygon, drawCircle, and drawPoint on touching bodies", timeoutMs = 15_000L) {
        val world = World2D(gravity = Vec2(0f, -9.8f))
        val drawer = Canvas2DPhysicsDebugDrawer()
        val surface = DefaultCpuImageBuffer(128, 128)
        val baseCtx = surface.context2D

        // Create two overlapping bodies so drawContacts -> drawPoint fires during drawWorld
        val ground = world.createBody(BodyDef2D(type = BodyType2D.STATIC, position = Vec2(0f, 0f)))
        ground.createFixture(CircleShape2D(1f))
        val ball = world.createBody(BodyDef2D(type = BodyType2D.DYNAMIC, position = Vec2(0f, 1.2f)))
        ball.createFixture(CircleShape2D(0.5f), density = 1f)
        world.step(1f / 60f)

        // Direct calls with null activeContext
        drawer.drawPolygon(emptyList(), RgbaColor.WHITE)
        drawer.drawPolygon(listOf(Vec2(0f, 0f), Vec2(1f, 0f), Vec2(0f, 1f)), RgbaColor.WHITE)
        drawer.drawCircle(Vec2(0f, 0f), 0.5f, RgbaColor.WHITE)
        drawer.drawPoint(Vec2(0f, 0f), 4f, RgbaColor.RED)

        // Wrap ImageBuffer2DContext so drawCircle is invoked while activeContext is active inside drawWorld
        var invokedDrawCircle = false
        val proxyCtx = object : ImageBuffer2DContext by baseCtx {
            override fun setStrokeColor(color: RgbaColor) {
                baseCtx.setStrokeColor(color)
                if (!invokedDrawCircle) {
                    invokedDrawCircle = true
                    drawer.drawCircle(Vec2(0.25f, 0.25f), 0.5f, RgbaColor.GREEN)
                    drawer.drawPolygon(emptyList(), RgbaColor.WHITE)
                }
            }
        }

        drawer.drawAABBs = true
        drawer.drawContacts = true
        drawer.drawCenterOfMass = true
        drawer.drawWorld(world, proxyCtx)
        expect(invokedDrawCircle).toBe(true)

        // Default canvas argument on bindToCanvas2D(world) and clearBackground = false
        val subDefault = drawer.bindToCanvas2D(world)
        subDefault.dispose()
        val host = Game2DCanvasHost()
        try {
            val subNoClear = drawer.bindToCanvas2D(world, host.canvas, clearBackground = false)
            host.canvas.dispatchVBlankFrame(16.0)
            subNoClear.dispose()
        } finally {
            host.dispose()
        }
    }

    it("covers Sprite2DModule direct full drawImage without source rect and SvgPath2DParser degenerate numbers and arcs", timeoutMs = 15_000L) {
        val host = Game2DCanvasHost()
        try {
            val surface = DefaultCpuImageBuffer(64, 64)
            val ctx = surface.context2D

            // Sprite2DModule unattached & disabled early returns + full drawImage without source rect (line 56)
            val tex = DefaultCpuImageBuffer(16, 16)
            tex.context2D.setFillColor(RgbaColor(0, 200, 255, 255))
            tex.context2D.fillRect(0f, 0f, 16f, 16f)

            val standalone = Sprite2DModule(image = tex, width = 20f, height = 20f)
            standalone.isEnabled = false
            standalone.render(ctx)
            standalone.isEnabled = true
            standalone.render(ctx)

            val ent = host.scene.createEntity("W13SpriteOnly")
            ent.transform.setPosition2D(32f, 32f)
            val attached = ent.addModule(
                Sprite2DModule(
                    image = tex,
                    width = 24f,
                    height = 24f,
                    flipX = true,
                    flipY = false
                )
            )
            expect(attached.sourceWidth).toEqual(0f)
            attached.render(ctx)

            // Verify pixel output from full drawImage
            var bluePixels = 0
            val bytes = surface.bytes
            for (i in bytes.indices step 4) {
                val b = bytes[i + 2].toInt() and 0xFF
                if (b > 200) bluePixels++
            }
            expect(bluePixels > 50).toBe(true)

            // SvgPath2DParser readFloat with bare '+' / '-' / '.' (no digits -> lines 95-96) and tiny arc denom (line 388)
            val parsed = SvgPath2DParser.parseToPath("M + 10 10 L . 20 M 0 0 A 1 1 0 0 1 0.0000001 0 Z")
            expect(parsed).toBeNotNull()
            ctx.beginPath()
            SvgPath2DParser.traceOntoContext("M - 5 5 M 10 10 A 10 10 0 0 1 10.0000001 10 Z", ctx)
        } finally {
            host.dispose()
        }
    }
}

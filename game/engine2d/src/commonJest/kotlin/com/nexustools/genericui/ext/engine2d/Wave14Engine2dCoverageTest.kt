package com.nexustools.genericui.ext.engine2d

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.box2d.BodyType2D
import com.nexustools.genericui.ext.box2d.CircleShape2D
import com.nexustools.genericui.ext.box2d.JointDef2D
import com.nexustools.genericui.ext.box2d.JointType2D
import com.nexustools.genericui.ext.engine.math.Vec2f
import com.nexustools.genericui.ext.engine2d.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.engine2d.res.R
import com.nexustools.genericui.ext.engine2d.res.RC
import com.nexustools.genericui.ext.engine2d.res.Resource
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave14Engine2dCoverageSuite: JestSuiteNode = jestSuite("Wave14Engine2dCoverageTest") {

    it("covers Engine2D modules, unattached/disabled guards, properties, Game2DCanvasHost input wiring, and SvgPath2DParser", timeoutMs = 15_000L) {
        val surface = DefaultCpuImageBuffer(128, 128)
        val ctx = surface.context2D

        // Particle2D & ParticleEmitter2DModule defaults and disabled/empty render
        val particle = Particle2D(0f, 0f, 1f, 2f, 0f, 1.5f, 4f, 1f, RgbaColor.WHITE, RgbaColor.TRANSPARENT)
        expect(particle.lifetimeSeconds).toEqual(1.5f)
        expect(particle.startSize).toEqual(4f)
        expect(particle.endSize).toEqual(1f)
        expect(particle.startColor).toEqual(RgbaColor.WHITE)
        expect(particle.endColor).toEqual(RgbaColor.TRANSPARENT)

        val emitter = ParticleEmitter2DModule()
        expect(emitter.emissionRatePerSecond).toEqual(20f)
        expect(emitter.maxParticles).toEqual(256)
        expect(emitter.particleLifetimeSeconds).toEqual(1.2f)
        expect(emitter.initialSpeedMin).toEqual(40f)
        expect(emitter.initialSpeedMax).toEqual(120f)
        expect(emitter.spreadAngleRad > 0f).toBe(true)
        expect(emitter.directionAngleRad < 0f).toBe(true)
        expect(emitter.gravity.y > 0f).toBe(true)
        expect(emitter.startSize).toEqual(8f)
        expect(emitter.endSize).toEqual(1f)
        expect(emitter.startColor.a).toEqual(255)
        expect(emitter.endColor.a).toEqual(0)
        expect(emitter.zOrder).toEqual(5)
        expect(emitter.isEmitting).toBe(true)
        emitter.render(ctx)

        // Sprite2DModule defaults & flipX/flipY
        val sprite = Sprite2DModule(flipX = true, flipY = true)
        expect(sprite.image).toBeNull()
        expect(sprite.width).toEqual(64f)
        expect(sprite.height).toEqual(64f)
        expect(sprite.tintColor).toEqual(RgbaColor.WHITE)
        expect(sprite.anchor).toEqual(Vec2f(0.5f, 0.5f))
        expect(sprite.flipX).toBe(true)
        expect(sprite.flipY).toBe(true)
        expect(sprite.zOrder).toEqual(0)
        expect(sprite.sourceX).toEqual(0f)
        expect(sprite.sourceY).toEqual(0f)
        expect(sprite.sourceWidth).toEqual(0f)
        expect(sprite.sourceHeight).toEqual(0f)

        // SpriteSheetAnimationModule empty/paused early returns
        val sheetAnim = SpriteSheetAnimationModule(isPlaying = false)
        expect(sheetAnim.frames.isEmpty()).toBe(true)
        expect(sheetAnim.loop).toBe(true)
        sheetAnim.onRenderVBlank(1L, 0.016f, 16.0)
        sheetAnim.applyCurrentFrame()

        // Camera2DModule unattached early returns & defaults
        val cam = Camera2DModule()
        expect(cam.viewportWidth).toEqual(800f)
        expect(cam.viewportHeight).toEqual(600f)
        expect(cam.zoom).toEqual(1f)
        expect(cam.pixelsPerUnit).toEqual(1f)
        expect(cam.followTarget).toBeNull()
        expect(cam.followSmoothing).toEqual(8f)
        expect(cam.shakeIntensity).toEqual(0f)
        expect(cam.shakeDecayPerSecond).toEqual(25f)
        cam.onTick(0.016f)
        cam.applyTransform(ctx)
        expect(cam.worldToScreen(Vec2f(10f, 20f))).toEqual(Vec2f(410f, 320f))
        expect(cam.screenToWorld(Vec2f(410f, 320f))).toEqual(Vec2f(10f, 20f))

        // Tilemap2DModule out-of-bounds, unattached, disabled, unmapped tile color
        val tilemap = Tilemap2DModule(columns = 2, rows = 2)
        expect(tilemap.columns).toEqual(2)
        expect(tilemap.rows).toEqual(2)
        expect(tilemap.tileWidth).toEqual(32f)
        expect(tilemap.tileHeight).toEqual(32f)
        expect(tilemap.tilesetImage).toBeNull()
        expect(tilemap.tilesetColumns).toEqual(8)
        tilemap.setTile(-1, 0, 5)
        expect(tilemap.getTile(-1, 0)).toEqual(-1)
        tilemap.setTile(0, 0, 99) // unmapped color uses fallback
        tilemap.render(ctx) // unattached
        tilemap.isEnabled = false
        tilemap.render(ctx) // disabled

        // SvgCharacter2DModule unattached & disabled
        val svgChar = SvgCharacter2DModule()
        expect(svgChar.skeleton.bones.isNotEmpty()).toBe(true)
        expect(svgChar.zOrder).toEqual(0)
        expect(svgChar.drawBoneOverlay).toBe(false)
        svgChar.render(ctx)
        svgChar.isEnabled = false
        svgChar.render(ctx)

        // RigidBody2DModule, Collider2DModule, Joint2DModule unattached & attached
        val unattachedRb = RigidBody2DModule()
        expect(unattachedRb.bodyType).toEqual(BodyType2D.DYNAMIC)
        expect(unattachedRb.gravityScale).toEqual(1f)
        expect(unattachedRb.linearDamping).toEqual(0f)
        expect(unattachedRb.angularDamping).toEqual(0.05f)
        expect(unattachedRb.fixedRotation).toBe(false)
        unattachedRb.syncFromEntityBeforeStep()
        unattachedRb.syncToEntityAfterStep()
        unattachedRb.applyForce(1f, 0f)
        unattachedRb.applyImpulse(1f, 0f)

        val unattachedCol = Collider2DModule(CircleShape2D(0.5f))
        expect(unattachedCol.shape.radius).toEqual(0.5f)
        expect(unattachedCol.density).toEqual(1f)
        expect(unattachedCol.friction).toEqual(0.25f)
        expect(unattachedCol.restitution).toEqual(0.1f)
        expect(unattachedCol.isSensor).toBe(false)

        val host = Game2DCanvasHost()
        try {
            val physSub = PhysicsWorld2DSubsystem()
            expect(physSub.velocityIterations).toEqual(8)
            expect(physSub.positionIterations).toEqual(3)
            expect(physSub.debugDrawEnabled).toBe(false)
            expect(host.renderer.clearColor?.a).toEqual(255)
            host.scene.registerSubsystem(physSub)

            val entA = host.scene.createEntity("entA")
            val entB = host.scene.createEntity("entB")
            val rbA = entA.addModule(RigidBody2DModule())
            val rbB = entB.addModule(RigidBody2DModule(BodyType2D.STATIC))
            val colA = entA.addModule(Collider2DModule(CircleShape2D(0.5f)))
            colA.attachToBody(rbA.ensureBodyCreated()!!) // already attached early return
            val jointMod = Joint2DModule(entB) { bA, bB ->
                JointDef2D(type = JointType2D.DISTANCE, bodyA = bA, bodyB = bB, length = 2f)
            }
            expect(jointMod.otherEntity).toBe(entB)
            entA.addModule(jointMod)
            entA.addModule(sprite)
            tilemap.isEnabled = true
            entA.addModule(tilemap)

            // Canvas2DPhysicsDebugDrawer properties
            val dbg = Canvas2DPhysicsDebugDrawer()
            expect(dbg.pixelsPerMeter).toEqual(50f)
            expect(dbg.offsetX).toEqual(400f)
            expect(dbg.offsetY).toEqual(300f)
            expect(dbg.flipY).toBe(true)
            expect(dbg.drawShapes).toBe(true)
            expect(dbg.drawJoints).toBe(true)

            // Game2DCanvasHost input callbacks & scheduler & stepVBlank
            expect(host.scheduler.scene).toBe(host.scene)
            host.canvas.onPointerDown?.invoke(PointerEvent(x = 5f, y = 5f))
            host.canvas.onPointerMove?.invoke(PointerEvent(x = 6f, y = 6f))
            host.canvas.onPointerUp?.invoke(PointerEvent(x = 6f, y = 6f))
            host.canvas.onWheel?.invoke(WheelEvent(0f, 0f, 0f, 1f))
            host.canvas.onKeyDown?.invoke(KeyEvent("w", "KeyW"))
            host.canvas.onKeyUp?.invoke(KeyEvent("w", "KeyW"))
            host.stepVBlank(16.0)

            entA.removeModule(jointMod)
            entA.removeModule(colA)
            entA.removeModule(rbA)
            entB.removeModule(rbB)
        } finally {
            host.dispose()
        }

        // SvgPath2DParser full command set + truncated/degenerate edge cases
        val parsed = SvgPath2DParser.parseToPath("M 0 0 L 10 0 l 5 5 H 20 h 5 V 20 v 5 C 25 30 20 35 15 35 c -5 0 -10 -5 -10 -10 S 0 20 5 15 s 5 -5 10 0 Q 20 10 25 15 q 5 5 10 0 T 40 20 t 5 5 A 10 10 0 0 1 50 30 a 5 5 0 1 0 5 5 Z")
        expect(parsed.flattenSubpaths().isNotEmpty()).toBe(true)
        SvgPath2DParser.traceOntoContext("M 1e2 2 L 3 4 Z", ctx, beginNewPath = true)
        for (bad in listOf("", "M", "M 1", "M 1e", "L", "H", "V", "C 1 2", "S 1", "Q 1", "T", "A 1 2 0 0 1 3")) {
            SvgPath2DParser.parseToPath(bad)
        }
    }

    it("covers com.nexustools.genericui.ext.engine2d.res R, RC, Resource, and GeneratedResourceRegistry", timeoutMs = 15_000L) {
        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0D61, ResourceType.STRING, "w14_e2d_str")
        val rawId = ResourceID(0x709F0D62, ResourceType.RAW, "w14_e2d_raw")
        expect(Resource.getString(strId)).toEqual("w14_e2d_str")
        expect(RC.getString(strId)).toEqual("w14_e2d_str")
        expect(RC.getString(strId, "arg")).toEqual("w14_e2d_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(RC.icon(rawId).startsWith("res://")).toBe(true)
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}

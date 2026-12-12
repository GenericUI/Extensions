package com.nexustools.genericui.ext.engine2d

import com.nexustools.genericui.ext.box2d.BodyType2D
import com.nexustools.genericui.ext.box2d.JointDef2D
import com.nexustools.genericui.ext.box2d.JointType2D
import com.nexustools.genericui.ext.box2d.Vec2
import com.nexustools.genericui.ext.engine.math.Vec2f
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine.scene.GameScene
import com.nexustools.genericui.ext.engine.svg.Bone2D
import com.nexustools.genericui.ext.engine.svg.Skeleton2D
import com.nexustools.genericui.ext.engine.svg.SvgBonePart
import com.nexustools.genericui.ext.engine.svg.SvgCirclePrimitive
import com.nexustools.genericui.ext.engine.svg.SvgPathPrimitive
import com.nexustools.genericui.ext.engine.svg.SvgPolygonPrimitive
import com.nexustools.genericui.ext.engine.svg.SvgRectPrimitive
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI

@JestSuite
val engine2DModulesAndSvgParserSuite: JestSuiteNode = jestSuite("Engine2DModulesAndSvgParserTest") {

    it("camera2DFollowShakeTransformAndCoordinateConversionWork", timeoutMs = 15_000L) {
        val scene = GameScene("Cam2D")
        val target = scene.createEntity("Target").apply {
            transform.setPosition2D(100f, 50f)
        }
        val camEntity = scene.createEntity("Cam").apply {
            transform.setPosition2D(0f, 0f)
            transform.rotation2DRad = 0.25f
        }
        val cam = camEntity.addModule(
            Camera2DModule(
                viewportWidth = 800f,
                viewportHeight = 600f,
                zoom = 2f,
                pixelsPerUnit = 1f,
                followTarget = target,
                followSmoothing = 10f
            )
        )
        cam.triggerShake(12f)
        expect(cam.shakeIntensity).toBeCloseTo(12f, 4)

        val acc = FixedStepAccumulator(1f / 60f)
        scene.stepLogicTick(0.05f, acc)
        expect(camEntity.transform.position.x > 10f).toBe(true)
        expect(cam.shakeIntensity < 12f).toBe(true)

        // Advance enough to decay shake to 0
        repeat(40) { scene.stepLogicTick(0.05f, acc) }
        expect(cam.shakeIntensity).toEqual(0f)

        val worldPt = Vec2f(120f, 70f)
        val screenPt = cam.worldToScreen(worldPt)
        val roundTrip = cam.screenToWorld(screenPt)
        expect(roundTrip.x).toBeCloseTo(worldPt.x, 3)
        expect(roundTrip.y).toBeCloseTo(worldPt.y, 3)

        val surface = DefaultCpuImageBuffer(200, 150)
        cam.applyTransform(surface.context2D)
        scene.dispose()
    }

    it("sprite2DSpriteSheetAnimationTilemapAndParticlesSimulateAndRender", timeoutMs = 15_000L) {
        val scene = GameScene("Render2D")
        val atlas = DefaultCpuImageBuffer(32, 32)
        // Fill atlas pixel region with bright green
        val atlasCtx = atlas.context2D
        atlasCtx.setFillColor(RgbaColor(0, 255, 0, 255))
        atlasCtx.fillRect(0f, 0f, 32f, 32f)

        val spriteEntity = scene.createEntity("HeroSprite").apply {
            transform.setPosition2D(64f, 64f)
        }
        val sprite = spriteEntity.addModule(
            Sprite2DModule(
                image = atlas,
                width = 32f,
                height = 32f,
                flipX = true,
                flipY = false,
                zOrder = 2
            )
        )
        val anim = spriteEntity.addModule(SpriteSheetAnimationModule(loop = false, isPlaying = true))
        anim.setGrid(columns = 2, rows = 1, frameWidth = 16f, frameHeight = 16f, frameDurationSeconds = 0.1f)
        expect(anim.frames.size).toEqual(2)
        expect(sprite.sourceWidth).toBeCloseTo(16f, 4)

        scene.renderAtVBlank(0L, 0f, 0.0)
        scene.renderAtVBlank(1L, 0.12f, 120.0)
        expect(anim.currentFrameIndex).toEqual(1)
        scene.renderAtVBlank(2L, 0.15f, 270.0)
        expect(anim.isPlaying).toBe(false)

        // Loop mode wraps back to 0
        anim.loop = true
        anim.isPlaying = true
        scene.renderAtVBlank(3L, 0.12f, 390.0)
        expect(anim.currentFrameIndex).toEqual(0)

        // Tilemap with atlas + out-of-bounds checks
        val mapEntity = scene.createEntity("Map").apply {
            transform.setPosition2D(0f, 0f)
        }
        val tilemap = mapEntity.addModule(
            Tilemap2DModule(columns = 2, rows = 2, tileWidth = 16f, tileHeight = 16f, tilesetImage = atlas, tilesetColumns = 2)
        )
        tilemap.setTile(0, 0, 0)
        tilemap.setTile(-1, 0, 5)
        expect(tilemap.getTile(-1, 0)).toEqual(-1)
        expect(tilemap.getTile(0, 0)).toEqual(0)

        // Solid sprite quad fallback (image = null)
        val solidEntity = scene.createEntity("SolidQuad").apply {
            transform.setPosition2D(100f, 100f)
        }
        solidEntity.addModule(Sprite2DModule(image = null, width = 20f, height = 20f, tintColor = RgbaColor(255, 0, 0, 200), zOrder = 1))

        // Particle emitter rate + max cap + lifetime expiry
        val emitterEntity = scene.createEntity("FX").apply {
            transform.setPosition2D(50f, 50f)
        }
        val emitter = emitterEntity.addModule(
            ParticleEmitter2DModule(
                emissionRatePerSecond = 100f,
                maxParticles = 5,
                particleLifetimeSeconds = 0.2f
            )
        )
        val acc = FixedStepAccumulator(1f / 60f)
        scene.stepLogicTick(0.1f, acc)
        expect(emitter.activeParticleCount).toEqual(5) // capped at maxParticles
        emitter.isEmitting = false
        scene.stepLogicTick(0.3f, acc)
        expect(emitter.activeParticleCount).toEqual(0) // expired
        emitter.emitBurst(3)
        expect(emitter.activeParticleCount).toEqual(3)

        val surface = DefaultCpuImageBuffer(160, 160)
        val renderer = Engine2DSceneRenderer(clearColor = null)
        renderer.render(scene, surface.context2D)

        scene.dispose()
    }

    it("physics2DSubsystemKinematicRigidBodyJoint2DAndSvgPrimitivesRenderCompletely", timeoutMs = 15_000L) {
        val scene = GameScene("PhysAndSvg")
        val phys = scene.registerSubsystem(PhysicsWorld2DSubsystem(gravity = Vec2(0f, -10f)).apply {
            debugDrawEnabled = true
        })

        val anchor = scene.createEntity("Anchor").apply {
            transform.setPosition2D(0f, 0f)
            addModule(RigidBody2DModule(BodyType2D.KINEMATIC))
            addModule(Collider2DModule.circle(0.5f))
        }
        val dyn = scene.createEntity("Dyn").apply {
            transform.setPosition2D(2f, 0f)
            val rb = addModule(RigidBody2DModule(BodyType2D.DYNAMIC))
            addModule(Collider2DModule.box(1f, 1f))
            addModule(Joint2DModule(anchor) { a, b ->
                JointDef2D(type = JointType2D.DISTANCE, bodyA = a, bodyB = b, length = 2f)
            })
            rb.applyForce(10f, 0f)
            rb.applyImpulse(1f, 0f)
        }

        // Move kinematic anchor before step -> syncFromEntityBeforeStep transfers it
        anchor.transform.setPosition2D(1f, 0f)
        val acc = FixedStepAccumulator(1f / 60f)
        scene.stepLogicTick(1f / 60f, acc)
        expect(anchor.getModule<RigidBody2DModule>()?.body?.position?.x ?: 0f).toBeCloseTo(1f, 3)
        expect(dyn.getModule<Joint2DModule>()?.joint).toBeNotNull()

        // Full SVG path parser commands + SvgCharacter2DRenderer all 4 primitives
        val skeleton = Skeleton2D(
            bones = listOf(Bone2D("root", lengthPx = 24f)),
            initialParts = listOf(
                SvgBonePart("root", SvgCirclePrimitive(0f, 0f, 10f), fillHex = "#ff0000", strokeHex = "#ffffff", strokeWidth = 2f, zOrder = 1),
                SvgBonePart("root", SvgRectPrimitive(-8f, -8f, 16f, 16f, cornerRadius = 3f), fillHex = "#00ff00", strokeHex = "#111111", strokeWidth = 1f, zOrder = 2),
                SvgBonePart("root", SvgRectPrimitive(0f, 0f, 8f, 8f, cornerRadius = 0f), fillHex = "#0000ff", zOrder = 3),
                SvgBonePart("root", SvgPolygonPrimitive(listOf(Vec2f(0f, 0f), Vec2f(10f, 0f), Vec2f(5f, 10f))), fillHex = "#ffff00", strokeHex = "#000000", strokeWidth = 1f, zOrder = 4),
                SvgBonePart("root", SvgPathPrimitive("M 0 0 L 10 0 H 20 V 10 h -5 v 5 m 2 2 l 4 4 C 10 10 15 15 20 20 S 30 30 35 25 c 1 1 2 2 3 3 s 2 2 4 0 Q 20 40 10 30 T 0 20 q 2 2 4 0 t 4 -2 A 10 5 30 1 0 25 10 a 0 0 0 0 1 2 2 Z"), fillHex = "#ff00ff", strokeHex = "#ffffff", strokeWidth = 1f, zOrder = 5),
                SvgBonePart("missingBone", SvgCirclePrimitive(0f, 0f, 5f), fillHex = "#ffffff")
            )
        )
        val surface = DefaultCpuImageBuffer(128, 128)
        SvgCharacter2DRenderer.render(skeleton, surface.context2D, drawBoneOverlay = true)

        val renderer = Engine2DSceneRenderer()
        renderer.render(scene, surface.context2D)

        expect(scene.unregisterSubsystem(phys)).toBe(true)
        scene.dispose()
    }
}

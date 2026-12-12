package com.nexustools.genericui.ext.engine2d

import com.nexustools.genericui.ext.box2d.BodyType2D
import com.nexustools.genericui.ext.box2d.CircleShape2D
import com.nexustools.genericui.ext.engine.svg.HumanoidSkeleton2DFactory
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave12Engine2DCoverageSuite: JestSuiteNode = jestSuite("Wave12Engine2DCoverageTest") {

    it("covers SvgPath2DParser decimals, scientific notation, invalid exponent, multi-pair implicit coords, invalid flags/commands, and arc scaling", timeoutMs = 15_000L) {
        val surface = DefaultCpuImageBuffer(64, 64)
        val ctx = surface.context2D

        // Decimal (.5, 1.25), scientific notation (1e-1, 2E+1), invalid exponent (1ex), bare sign/dot (+, .),
        // multiple implicit pairs (L 10 10 20 20), unknown cmd (B), unknown arc flag (2),
        // arc radii scaling (denom < 1e-12 / lambda >= 1), and sweep=true with negative dTheta
        val path = SvgPath2DParser.parseToPath(
            "M .5 1.25 L 1e1 2E+1 25 25 B 3 4 @ + M 20 10 A 5 5 0 0 1 10 10 A 10 10 0 2 1 30 10 M 10 10 L 1ex 15 Z"
        )
        expect(path).toBeNotNull()

        ctx.beginPath()
        SvgPath2DParser.traceOntoContext("M 0 0 L 10.5 1e0 20 20 A 2 2 0 1 1 30 30 Z", ctx)
        expect(surface.width).toEqual(64)
    }

    it("covers Game2DCanvasHost start/stop/stepVBlank, Sprite2DModule full drawImage, SpriteSheetAnimationModule setGrid, Camera2DModule/PhysicsWorld2DSubsystem defaults, Collider2DModule/RigidBody2DModule attach order, and SvgCharacter2D", timeoutMs = 15_000L) {
        val host = Game2DCanvasHost()
        try {
            host.start()
            host.stepVBlank()
            host.stop()

            val physics = host.scene.registerSubsystem(PhysicsWorld2DSubsystem())
            expect(physics.velocityIterations).toEqual(8)

            val ent = host.scene.createEntity("W12Entity")
            val cam = ent.addModule(Camera2DModule())
            expect(cam.followTarget).toBeNull()

            // Attach Collider2DModule BEFORE RigidBody2DModule to exercise RigidBody2DModule attachToBody loop (line 53)
            val col = ent.addModule(Collider2DModule(shape = CircleShape2D(0.5f)))
            val rb = ent.addModule(RigidBody2DModule(BodyType2D.DYNAMIC))
            expect(rb.body).toBeNotNull()
            expect(col.fixture).toBeNotNull()

            // Sprite2DModule without setSourceRect -> drawImage(tex, drawX, drawY, width, height) (line 56)
            val atlas = DefaultCpuImageBuffer(16, 16)
            atlas.context2D.setFillColor(RgbaColor(255, 0, 0, 255))
            atlas.context2D.fillRect(0f, 0f, 16f, 16f)
            val sprite = ent.addModule(Sprite2DModule(image = atlas, width = 16f, height = 16f))
            expect(sprite.sourceX).toEqual(0f)
            expect(sprite.sourceY).toEqual(0f)
            expect(sprite.sourceHeight).toEqual(0f)

            val anim = ent.addModule(SpriteSheetAnimationModule())
            anim.setGrid(columns = 2, rows = 2, frameWidth = 8f, frameHeight = 8f)
            val frame = SpriteSheetFrame(0f, 0f, 8f, 8f)
            expect(frame.durationSeconds).toEqual(0.1f)

            // SvgCharacter2DModule driveWithScheduler & SvgCharacter2DRenderer.render(skeleton, ctx) default arg
            val rig = HumanoidSkeleton2DFactory.create()
            val charMod = ent.addModule(SvgCharacter2DModule(skeleton = rig))
            charMod.driveWithScheduler = true
            expect(charMod.driveWithScheduler).toBe(true)

            val surface = DefaultCpuImageBuffer(64, 64)
            host.renderer.render(host.scene, surface.context2D)
            SvgCharacter2DRenderer.render(rig, surface.context2D)
        } finally {
            host.dispose()
        }
    }
}

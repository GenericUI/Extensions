package com.nexustools.genericui.ext.engine3d

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.box3d.BodyType3D
import com.nexustools.genericui.ext.box3d.BoxShape3D
import com.nexustools.genericui.ext.box3d.FixedJoint3D
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.engine.math.Vec3f
import com.nexustools.genericui.ext.engine.scene.GameScene
import com.nexustools.genericui.ext.threejs.animation.AnimationClip
import com.nexustools.genericui.ext.threejs.core.Object3D
import com.nexustools.genericui.ext.threejs.scenes.Scene
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave14Engine3dCoverageSuite: JestSuiteNode = jestSuite("Wave14Engine3dCoverageTest") {

    beforeEach {
        Canvas3DRegistry.overrideAllSupportForTesting()
    }

    afterEach {
        Canvas3DRegistry.resetForTesting()
    }

    it("covers Engine3D module defaults, unattached/missing-subsystem guards, Game3DCanvasHost input & start/stop, and ProceduralHumanoidRig3D", timeoutMs = 15_000L) {
        // Unattached & default module coverage
        val colMod = Collider3DModule(BoxShape3D())
        expect(colMod.shape is BoxShape3D).toBe(true)
        expect(colMod.density).toEqual(1f)
        expect(colMod.friction).toEqual(0.5f)
        expect(colMod.restitution).toEqual(0.1f)
        expect(colMod.isSensor).toBe(false)
        expect(colMod.collider).toBeNull()

        val rbMod = RigidBody3DModule()
        expect(rbMod.bodyType).toEqual(BodyType3D.DYNAMIC)
        expect(rbMod.gravityScale).toEqual(1f)
        expect(rbMod.linearDamping).toEqual(0.01f)
        expect(rbMod.angularDamping).toEqual(0.05f)
        expect(rbMod.lockRotations).toBe(false)
        rbMod.syncFromEntityBeforeStep()
        rbMod.syncToEntityAfterStep()

        val ccMod = CharacterController3DModule()
        expect(ccMod.maxSlopeAngleRad > 0f).toBe(true)
        expect(ccMod.maxStepHeight).toEqual(0.35f)
        expect(ccMod.skinWidth).toEqual(0.02f)
        expect(ccMod.controller).toBeNull()
        expect(ccMod.isGrounded).toBe(false)
        expect(ccMod.move(Vec3f(1f, 0f, 0f), 0.016f)).toEqual(Vec3f.ZERO)

        val followCam = FollowCamera3DModule()
        expect(followCam.target).toBeNull()
        expect(followCam.offset).toEqual(Vec3f(0f, 3f, 6f))
        expect(followCam.lookAtOffset).toEqual(Vec3f(0f, 1f, 0f))
        expect(followCam.damping).toEqual(8f)
        followCam.snapToTarget()
        followCam.updateFollow(0.016f)

        val nodeBind = Node3DBindingModule()
        expect(nodeBind.autoMountInScene).toBe(true)
        nodeBind.syncFromEntity()
        nodeBind.syncToEntity()

        val defaultMesh = MeshRenderer3DModule()
        expect(defaultMesh.object3D != null).toBe(true)

        // SceneGraph3DSubsystem unattached onRenderVBlank
        val unattachedSg = SceneGraph3DSubsystem()
        unattachedSg.onRenderVBlank(1L, 0.016f, 16.0)

        // ProceduralHumanoidRig3D clip & bone accessors
        val rig = ProceduralHumanoidRig3D.create()
        expect(rig.boneMap.isNotEmpty()).toBe(true)
        expect(rig.rootBone.name).toEqual("pelvis")
        expect(rig.walkClip.name).toEqual("walk")
        expect(rig.runClip.name).toEqual("run")
        expect(rig.waveClip.name).toEqual("wave")
        expect(rig.attackClip.name).toEqual("attack")

        // SkeletalModel3DModule unnamed rootObject, playClip, missing bone
        val unnamedRoot = Object3D()
        val skelMod = SkeletalModel3DModule(rootObject = unnamedRoot)
        expect(skelMod.rootObject).toBe(unnamedRoot)
        expect(skelMod.skeleton).toBeNull()
        expect(skelMod.clips.isEmpty()).toBe(true)
        expect(skelMod.proceduralRig).toBeNull()
        expect(skelMod.mixer != null).toBe(true)
        expect(skelMod.activeClipLoop).toBe(true)
        expect(skelMod.getBone("missing")).toBeNull()
        skelMod.playClip(AnimationClip("empty", 0.5f, emptyList()), loop = false)
        expect(skelMod.activeClipLoop).toBe(false)
        skelMod.animateBoneLambda("missingBone", 0.2f) { _, _ -> }

        // Game3DCanvasHost + SceneGraph3DSubsystem + PhysicsWorld3DSubsystem
        val host = Game3DCanvasHost()
        try {
            expect(host.renderer != null).toBe(true)
            expect(host.threeScene != null).toBe(true)
            expect(host.activeCamera.position.z).toEqual(6f)
            expect(host.scheduler.scene).toBe(host.scene)

            val sgSub = host.scene.registerSubsystem(SceneGraph3DSubsystem(host.threeScene))
            val physSub = PhysicsWorld3DSubsystem(threeScene = host.threeScene)
            expect(physSub.threeScene).toBe(host.threeScene)
            expect(physSub.debugRenderer).toBeNotNull()
            physSub.debugDrawEnabled = true
            expect(physSub.attachDebugScene(host.threeScene)).toBe(physSub.debugRenderer!!)
            host.scene.registerSubsystem(physSub)
            expect(sgSub != null).toBe(true)

            val entA = host.scene.createEntity("EntityA")
            val entB = host.scene.createEntity("EntityB")
            entA.addModule(skelMod)
            expect(unnamedRoot.name).toEqual("EntityA")
            skelMod.animateBoneLambda("missingBone", 0.2f) { _, _ -> } // attached missing bone

            val jointMod = Joint3DModule(entB) { bA, bB -> FixedJoint3D(bA, bB) }
            expect(jointMod.otherEntity).toBe(entB)
            entA.addModule(jointMod) // missing RigidBody3DModule early return

            entA.addModule(colMod) // missing RigidBody3DModule early return
            entA.addModule(rbMod)
            entA.addModule(defaultMesh)
            colMod.attachToBody(rbMod.ensureBodyCreated()!!)
            colMod.attachToBody(rbMod.ensureBodyCreated()!!) // already attached early return

            val rbB = entB.addModule(RigidBody3DModule(BodyType3D.STATIC))
            rbB.ensureBodyCreated()
            val orbB = entB.addModule(OrbitCamera3DModule())
            expect(orbB.controls != null).toBe(true)
            val jointMod2 = Joint3DModule(entB) { bA, bB -> FixedJoint3D(bA, bB) }
            entA.addModule(jointMod2)

            // Input & VBlank & start/stop
            host.canvas.onPointerDown?.invoke(PointerEvent(x = 1f, y = 2f))
            host.canvas.onPointerMove?.invoke(PointerEvent(x = 2f, y = 3f))
            host.canvas.onPointerUp?.invoke(PointerEvent(x = 2f, y = 3f))
            host.canvas.onWheel?.invoke(WheelEvent(0f, 0f, 0f, 1f))
            host.canvas.onKeyDown?.invoke(KeyEvent("w", "KeyW"))
            host.canvas.onKeyUp?.invoke(KeyEvent("w", "KeyW"))
            host.start()
            host.stepVBlank(16.0)
            host.stop()

            entA.removeModule(jointMod)
            entA.removeModule(jointMod2)
            entA.removeModule(colMod)
            entA.removeModule(rbMod)
        } finally {
            host.dispose()
        }
    }
}

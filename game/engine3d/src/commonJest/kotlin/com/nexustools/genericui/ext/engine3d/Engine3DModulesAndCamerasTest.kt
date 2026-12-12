package com.nexustools.genericui.ext.engine3d

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.ext.box3d.BodyType3D
import com.nexustools.genericui.ext.box3d.FixedJoint3D
import com.nexustools.genericui.ext.box3d.Vec3
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.engine.math.Vec3f
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine.scene.GameScene
import com.nexustools.genericui.ext.threejs.animation.AnimationClip
import com.nexustools.genericui.ext.threejs.animation.KeyframeTrack
import com.nexustools.genericui.ext.threejs.core.Object3D
import com.nexustools.genericui.ext.threejs.geometries.SphereGeometry
import com.nexustools.genericui.ext.threejs.materials.MeshStandardMaterial
import com.nexustools.genericui.ext.threejs.math.Color
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val engine3DModulesAndCamerasSuite: JestSuiteNode = jestSuite("Engine3DModulesAndCamerasTest") {

    beforeEach {
        Canvas3DRegistry.overrideAllSupportForTesting()
    }

    afterEach {
        Canvas3DRegistry.resetForTesting()
    }

    it("followCameraOrbitCameraNodeBindingLightsAndSceneGraphSyncProperly", timeoutMs = 15_000L) {
        val scene = GameScene("Scene3D")
        // Pre-existing entity with Node3DBindingModule attached before SceneGraph3DSubsystem
        val propEntity = scene.createEntity("Prop").apply {
            transform.setPosition(1f, 2f, 3f).setScale(2f, 2f, 2f)
        }
        val nodeMod = propEntity.addModule(Node3DBindingModule(Object3D()))
        val sg = scene.registerSubsystem(SceneGraph3DSubsystem())
        expect(sg.threeScene.children.contains(nodeMod.object3D)).toBe(true)

        // syncToEntity transfers Object3D edits back to SceneEntity
        nodeMod.object3D.position.set(4f, 5f, 6f)
        nodeMod.syncToEntity()
        expect(propEntity.transform.position).toEqual(Vec3f(4f, 5f, 6f))

        // Lights & MeshRenderer
        val sunEntity = scene.createEntity("Sun").apply {
            addModule(DirectionalLight3DModule(Color(0xffeedd), intensity = 1.5f))
        }
        val lampEntity = scene.createEntity("Lamp").apply {
            addModule(PointLight3DModule(Color(0x00ffaa), intensity = 2.5f, distance = 15f, decay = 1.5f))
        }
        val meshEntity = scene.createEntity("SphereMesh").apply {
            addModule(MeshRenderer3DModule(SphereGeometry(0.5f), MeshStandardMaterial(color = Color(0x3366ff))))
        }
        expect(sunEntity.getModule<DirectionalLight3DModule>()?.light?.intensity).toBeCloseTo(1.5f, 4)
        expect(lampEntity.getModule<PointLight3DModule>()?.light?.distance).toBeCloseTo(15f, 4)
        expect(meshEntity.getModule<MeshRenderer3DModule>()?.mesh).toBeNotNull()

        // FollowCamera3DModule: snap, smooth damping, instant damping <= 0
        val target = scene.createEntity("Target").apply { transform.setPosition(0f, 0f, 0f) }
        val followCamEntity = scene.createEntity("FollowCam")
        val followCam = followCamEntity.addModule(
            FollowCamera3DModule(
                target = target,
                offset = Vec3f(0f, 4f, 8f),
                lookAtOffset = Vec3f(0f, 1f, 0f),
                damping = 10f
            )
        )
        expect(followCamEntity.transform.position).toEqual(Vec3f(0f, 4f, 8f))

        target.transform.setPosition(10f, 0f, 0f)
        val acc = FixedStepAccumulator(1f / 60f)
        scene.stepLogicTick(0.1f, acc)
        expect(followCamEntity.transform.position.x > 1f).toBe(true)
        expect(followCam.camera.position.x > 1f).toBe(true)

        followCam.damping = 0f
        scene.renderAtVBlank(1L, 0.016f, 16.0)
        expect(followCamEntity.transform.position.x).toBeCloseTo(10f, 3)

        // OrbitCamera3DModule
        val orbitEntity = scene.createEntity("OrbitCam").apply {
            transform.setPosition(0f, 2f, 5f)
        }
        val orbit = orbitEntity.addModule(OrbitCamera3DModule())
        orbit.attachToCanvas(Canvas3D())
        scene.stepLogicTick(1f / 60f, acc)
        expect(orbit.camera.position.z).toBeCloseTo(5f, 2)

        // Detach nodeMod
        expect(propEntity.removeModule(nodeMod)).toBe(true)
        expect(sg.threeScene.children.contains(nodeMod.object3D)).toBe(false)
        scene.dispose()
    }

    it("physics3DSubsystemJoint3DModuleSkeletalTracksAndBoneLambdasWork", timeoutMs = 15_000L) {
        val scene = GameScene("Phys3D")
        val sg = scene.registerSubsystem(SceneGraph3DSubsystem())
        val phys = scene.registerSubsystem(PhysicsWorld3DSubsystem(gravity = Vec3(0f, -9.81f, 0f)))
        phys.debugDrawEnabled = true
        expect(phys.debugRenderer).toBeNotNull()
        phys.updateDebugRenderer()

        val anchor = scene.createEntity("Anchor").apply {
            transform.setPosition(0f, 5f, 0f)
            addModule(RigidBody3DModule(BodyType3D.KINEMATIC))
            addModule(Collider3DModule.sphere(0.25f))
        }
        val bob = scene.createEntity("Bob").apply {
            transform.setPosition(0f, 3f, 0f)
            val rb = addModule(RigidBody3DModule(BodyType3D.DYNAMIC, lockRotations = true))
            addModule(Collider3DModule.box(0.3f, 0.3f, 0.3f))
            addModule(Joint3DModule(anchor) { a, b -> FixedJoint3D(a, b, localAnchorA = Vec3(0f, -2f, 0f)) })
            rb.applyForce(5f, 0f, 0f)
            rb.applyImpulse(1f, 0f, 0f)
        }

        // Move kinematic anchor before step
        anchor.transform.setPosition(1f, 5f, 0f)
        val acc = FixedStepAccumulator(1f / 60f)
        scene.stepLogicTick(1f / 60f, acc)
        expect(anchor.getModule<RigidBody3DModule>()?.body?.position?.x ?: 0f).toBeCloseTo(1f, 3)
        expect(bob.getModule<Joint3DModule>()?.joint).toBeNotNull()

        // SkeletalModel3DModule tracks: position, rotation, quaternion, scale + missing clip + stopClip
        val rig = ProceduralHumanoidRig3D.create()
        val customClip = AnimationClip(
            name = "custom",
            duration = 1f,
            tracks = listOf(
                KeyframeTrack("pelvis.position", floatArrayOf(0f, 1f), floatArrayOf(0f, 0f, 0f, 2f, 0f, 0f)),
                KeyframeTrack("upperArmL.rotation", floatArrayOf(0f, 1f), floatArrayOf(0f, 0f, 0f, 0f, 0f, 1f)),
                KeyframeTrack("forearmL.quaternion", floatArrayOf(0f, 1f), floatArrayOf(0f, 0f, 0f, 1f, 0f, 0.707f, 0f, 0.707f)),
                KeyframeTrack("head.scale", floatArrayOf(0f, 1f), floatArrayOf(1f, 1f, 1f, 2f, 2f, 2f))
            )
        )
        val rigEntity = scene.createEntity("Rig")
        val skelMod = rigEntity.addModule(
            SkeletalModel3DModule(
                rootObject = rig.skinnedMesh,
                skeleton = rig.skeleton,
                clips = mapOf("custom" to customClip),
                proceduralRig = rig
            )
        )
        expect(skelMod.playClip("missing")).toBe(false)
        expect(skelMod.playClip("custom", loop = false)).toBe(true)

        // Also exercise detached animateBoneLambda branch
        val detachedMod = SkeletalModel3DModule(ProceduralHumanoidRig3D.create())
        var detachedLambdaCount = 0
        val detachedClip = detachedMod.animateBoneLambda("head", durationSeconds = 0.5f) { bone, p ->
            bone.rotation.y = p
            detachedLambdaCount++
        }
        detachedClip.evaluateAtVBlank(0.0)
        detachedClip.evaluateAtVBlank(250.0)
        expect(detachedLambdaCount).toEqual(2)

        scene.renderAtVBlank(1L, 0f, 0.0)
        scene.renderAtVBlank(2L, 0.5f, 500.0)
        expect(skelMod.getBone("pelvis")!!.position.x).toBeCloseTo(1f, 3)
        expect(skelMod.getBone("head")!!.scale.x).toBeCloseTo(1.5f, 3)

        skelMod.stopClip()
        expect(skelMod.activeClip).toBeNull()
        expect(scene.unregisterSubsystem(phys)).toBe(true)
        expect(scene.unregisterSubsystem(sg)).toBe(true)
        scene.dispose()
    }
}

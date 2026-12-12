package com.nexustools.genericui.ext.threejs

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.threejs.animation.AnimationAction
import com.nexustools.genericui.ext.threejs.animation.AnimationClip
import com.nexustools.genericui.ext.threejs.animation.AnimationMixer
import com.nexustools.genericui.ext.threejs.animation.KeyframeTrack
import com.nexustools.genericui.ext.threejs.cameras.ArrayCamera
import com.nexustools.genericui.ext.threejs.cameras.PerspectiveCamera
import com.nexustools.genericui.ext.threejs.controls.OrbitControls
import com.nexustools.genericui.ext.threejs.controls.TransformControls
import com.nexustools.genericui.ext.threejs.core.BufferAttribute
import com.nexustools.genericui.ext.threejs.core.BufferGeometry
import com.nexustools.genericui.ext.threejs.core.Clock
import com.nexustools.genericui.ext.threejs.core.Object3D
import com.nexustools.genericui.ext.threejs.core.Raycaster
import com.nexustools.genericui.ext.threejs.geometries.BoxGeometry
import com.nexustools.genericui.ext.threejs.geometries.ConeGeometry
import com.nexustools.genericui.ext.threejs.geometries.CylinderGeometry
import com.nexustools.genericui.ext.threejs.geometries.PlaneGeometry
import com.nexustools.genericui.ext.threejs.geometries.SphereGeometry
import com.nexustools.genericui.ext.threejs.geometries.TorusGeometry
import com.nexustools.genericui.ext.threejs.lights.Light
import com.nexustools.genericui.ext.threejs.loaders.GltfAsset
import com.nexustools.genericui.ext.threejs.loaders.GltfJsonParser
import com.nexustools.genericui.ext.threejs.loaders.GltfLoader
import com.nexustools.genericui.ext.threejs.loaders.ObjLoader
import com.nexustools.genericui.ext.threejs.loaders.TextureLoader
import com.nexustools.genericui.ext.threejs.materials.MeshBasicMaterial
import com.nexustools.genericui.ext.threejs.math.Box2
import com.nexustools.genericui.ext.threejs.math.Box3
import com.nexustools.genericui.ext.threejs.math.Color
import com.nexustools.genericui.ext.threejs.math.Euler
import com.nexustools.genericui.ext.threejs.math.Frustum
import com.nexustools.genericui.ext.threejs.math.Matrix4
import com.nexustools.genericui.ext.threejs.math.Plane
import com.nexustools.genericui.ext.threejs.math.Quaternion
import com.nexustools.genericui.ext.threejs.math.Ray
import com.nexustools.genericui.ext.threejs.math.Sphere
import com.nexustools.genericui.ext.threejs.math.Vector2
import com.nexustools.genericui.ext.threejs.math.Vector3
import com.nexustools.genericui.ext.threejs.math.Vector4
import com.nexustools.genericui.ext.threejs.objects.Bone
import com.nexustools.genericui.ext.threejs.objects.Group
import com.nexustools.genericui.ext.threejs.objects.InstancedMesh
import com.nexustools.genericui.ext.threejs.objects.Line
import com.nexustools.genericui.ext.threejs.objects.LineSegments
import com.nexustools.genericui.ext.threejs.objects.Mesh
import com.nexustools.genericui.ext.threejs.objects.Points
import com.nexustools.genericui.ext.threejs.objects.Skeleton
import com.nexustools.genericui.ext.threejs.objects.SkinnedMesh
import com.nexustools.genericui.ext.threejs.objects.Sprite
import com.nexustools.genericui.ext.threejs.renderers.WebGLRenderTarget
import com.nexustools.genericui.ext.threejs.renderers.WebGLRenderer
import com.nexustools.genericui.ext.threejs.renderers.WebGLRendererConfig
import com.nexustools.genericui.ext.threejs.scenes.Fog
import com.nexustools.genericui.ext.threejs.scenes.FogExp2
import com.nexustools.genericui.ext.threejs.scenes.Scene
import com.nexustools.genericui.ext.threejs.textures.Texture
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

private fun w11PushF32(dst: MutableList<Byte>, v: Float) {
    val b = v.toBits()
    dst.add((b and 0xFF).toByte())
    dst.add(((b ushr 8) and 0xFF).toByte())
    dst.add(((b ushr 16) and 0xFF).toByte())
    dst.add(((b ushr 24) and 0xFF).toByte())
}

private fun w11PushU32(dst: MutableList<Byte>, v: Int) {
    dst.add((v and 0xFF).toByte())
    dst.add(((v ushr 8) and 0xFF).toByte())
    dst.add(((v ushr 16) and 0xFF).toByte())
    dst.add(((v ushr 24) and 0xFF).toByte())
}

@JestSuite
val wave11ThreeJsCoverageSuite: JestSuiteNode = jestSuite("Wave11ThreeJsCoverageTest") {

    beforeEach {
        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.OPENGL_ES,
            GpuBackendSupport(GpuBackendType.OPENGL_ES, hardwareAvailable = true, softwareAvailable = true)
        )
        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.VULKAN,
            GpuBackendSupport(GpuBackendType.VULKAN, hardwareAvailable = true, softwareAvailable = true)
        )
    }

    afterEach {
        Canvas3DRegistry.resetForTesting()
    }

    it("covers default constructors, getters/setters, math copy/identity/slerp/ray, and geometries", timeoutMs = 15_000L) {
        // Default constructors & property setters
        val lineDefault = Line()
        val lineSegDefault = LineSegments()
        val instDefault = InstancedMesh(BoxGeometry())
        instDefault.instanceColor = floatArrayOf(1f, 0f, 0f, 1f)
        val skinnedDefault = SkinnedMesh()
        skinnedDefault.pose() // null skeleton branch
        val ptsDefault = Points()
        val spriteDefault = Sprite()
        val boneA = Bone().apply { name = "BoneA" }
        val skel = Skeleton(listOf(boneA))
        expect(skel.getBoneByName("BoneA")).toBe(boneA)
        expect(skel.getBoneByName("Missing")).toBeNull()
        skinnedDefault.bind(skel)
        skinnedDefault.pose()

        expect(lineDefault.type).toEqual("Line")
        expect(lineSegDefault.type).toEqual("LineSegments")
        expect(instDefault.instanceColor?.size).toBe(4)
        expect(ptsDefault.type).toEqual("Points")
        expect(spriteDefault.type).toEqual("Sprite")

        // Geometries with default arguments & branch variants
        val coneDef = ConeGeometry()
        val planeDef = PlaneGeometry()
        val sphereOpen = SphereGeometry(1f, 3, 2, 0f, 1f, 0.2f, 1.0f)
        val cylOpen = CylinderGeometry(1f, 1f, 2f, 4, 1, openEnded = true)
        val torusSmall = TorusGeometry(1f, 0.2f, 2, 3)
        expect(coneDef.type).toEqual("ConeGeometry")
        expect(planeDef.type).toEqual("PlaneGeometry")
        expect(sphereOpen.vertexCount > 0).toBe(true)
        expect(cylOpen.vertexCount > 0).toBe(true)
        expect(torusSmall.vertexCount > 0).toBe(true)

        // Core: Clock, Object3D.parent, Raycaster.set, Cameras, Lights, Scenes, Fog, RenderTarget, Controls
        val clock = Clock()
        expect(clock.autoStart).toBe(true)
        val parentObj = Object3D()
        val childObj = Object3D()
        parentObj.add(childObj)
        expect(childObj.parent).toBe(parentObj)

        val rc = Raycaster()
        rc.set(Vector3(1f, 2f, 3f), Vector3(0f, 0f, -1f))
        expect(rc.ray.origin.x).toBe(1f)

        val arrCam = ArrayCamera()
        val perspCam = PerspectiveCamera().apply {
            filmOffset = 1.5f
            updateProjectionMatrix()
        }
        expect(arrCam.type).toEqual("ArrayCamera")
        expect(perspCam.filmOffset).toBe(1.5f)

        val light = Light()
        expect(light.type).toEqual("Light")

        val tex = Texture().apply {
            rotation = 0.5f
            needsUpdate = true
        }
        var texDisposed = false
        tex.addEventListener("dispose") { texDisposed = true }
        tex.dispose()
        expect(tex.version > 0).toBe(true)
        expect(texDisposed).toBe(true)

        val scene = Scene().apply {
            backgroundTexture = tex
            environment = tex
            overrideMaterial = MeshBasicMaterial()
            backgroundBlurriness = 0.25f
        }
        expect(scene.backgroundTexture).toBe(tex)
        expect(scene.environment).toBe(tex)
        expect(scene.overrideMaterial).toBeNotNull()
        expect(scene.backgroundBlurriness).toBe(0.25f)

        val fog = Fog()
        val fogExp = FogExp2()
        expect(fog.far).toBe(1000f)
        expect(fogExp.density > 0f).toBe(true)

        val rt = WebGLRenderTarget(8, 8).apply { scissorTest = true }
        rt.setSize(8, 8) // unchanged branch
        rt.setSize(16, 16)
        expect(rt.scissorTest).toBe(true)

        val orbit = OrbitControls(perspCam)
        orbit.enableDamping = true
        orbit.update(0.016f)
        expect(orbit.enableDamping).toBe(true)

        val tc = TransformControls(perspCam).apply {
            translationSnap = 0.5f
            rotationSnap = 0.1f
            scaleSnap = 0.25f
        }
        expect(tc.translationSnap).toBe(0.5f)
        expect(tc.rotationSnap).toBe(0.1f)
        expect(tc.scaleSnap).toBe(0.25f)

        // Math missed lines
        val e1 = Euler(0.2f, 0.3f, 0.4f)
        val e2 = Euler().copy(e1)
        expect(e2.y).toBe(0.3f)

        val v4 = Vector4().copy(Vector4(1f, 2f, 3f, 4f))
        expect(v4.w).toBe(4f)

        val q1 = Quaternion(0.1f, 0.2f, 0.3f, 0.4f).identity()
        expect(q1.w).toBe(1f)
        expect(q1.dot(Quaternion(0f, 0f, 0f, 1f))).toBe(1f)
        // slerp where cosHalfTheta >= 1f
        val qSame = Quaternion(0f, 0f, 0f, 1f).slerp(Quaternion(0f, 0f, 0f, 1f), 0.5f)
        expect(qSame.w).toBe(1f)

        // Ray.intersectBox with positive z direction (invdirz >= 0f)
        val posRay = Ray(Vector3(0f, 0f, 0f), Vector3(1f, 1f, 1f).normalize())
        expect(posRay.intersectBox(Box3(Vector3(1f, 1f, 1f), Vector3(3f, 3f, 3f)))).toBeNotNull()
        val b2 = Box2(Vector2(0f, 0f), Vector2(2f, 2f))
        expect(b2.intersectsBox(Box2(Vector2(1f, 1f), Vector2(3f, 3f)))).toBe(true)
        val sp = Sphere(Vector3(), 2f)
        expect(sp.containsPoint(Vector3(1f, 0f, 0f))).toBe(true)
        val pl = Plane(Vector3(0f, 1f, 0f), 0f)
        expect(pl.distanceToPoint(Vector3(0f, 3f, 0f))).toBe(3f)
        val fr = Frustum().setFromProjectionMatrix(perspCam.projectionMatrix)
        expect(fr.intersectsSphere(Sphere(Vector3(0f, 0f, -2f), 1f))).toBe(true)
    }

    it("covers AnimationMixer, AnimationClip, AnimationAction (root & 4-comp rotation), and KeyframeTrack", timeoutMs = 15_000L) {
        val root = Object3D().apply { name = "RootObj" }
        val mixer = AnimationMixer(root)
        expect(mixer.time).toBe(0f)

        // 4-component rotation track targeting "root" and 3-time interior evaluation
        val rotTrack = KeyframeTrack(
            name = "root.rotation",
            times = floatArrayOf(0f, 1f, 2f),
            values = floatArrayOf(
                0f, 0f, 0f, 1f,
                0f, 0.70710677f, 0f, 0.70710677f,
                0f, 1f, 0f, 0f
            ),
            valueSize = 4
        )
        // Evaluate at <= first time, interior time > times[1], and >= last time
        val evalStart = rotTrack.evaluateAt(-0.5f)
        expect(evalStart[3]).toBe(1f)
        val evalMid = rotTrack.evaluateAt(1.5f)
        expect(evalMid.size).toBe(4)
        val evalEnd = rotTrack.evaluateAt(3.0f)
        expect(evalEnd[1]).toBe(1f)

        // AnimationClip with default duration = -1f computed from tracks
        val clip = AnimationClip(name = "Spin", tracks = listOf(rotTrack))
        expect(clip.duration).toBe(2f)
        expect(AnimationClip.findByName(listOf(clip), "Spin")).toBe(clip)
        expect(AnimationClip.findByName(listOf(clip), "Missing")).toBeNull()

        val action = mixer.clipAction(clip)
        action.paused = false
        action.play()
        mixer.update(1.5f)
        expect(abs(root.quaternion.y) > 0.1f).toBe(true)

        mixer.stopAllAction()
        expect(action.isRunning()).toBe(false)

        // Also test AnimationAction constructor directly with default localRoot
        val directAction = AnimationAction(mixer, clip)
        expect(directAction.localRoot).toBe(root)
    }

    it("covers GltfLoader, GltfJsonParser, ObjLoader, and TextureLoader edge cases", timeoutMs = 15_000L) {
        // GltfJsonParser: empty array [], unterminated object, unterminated array
        val emptyArrObj = GltfJsonParser("{\"arr\":[]}").parseRoot()
        expect(emptyArrObj.arr("arr")?.items?.size).toBe(0)

        for (bad in listOf("{\"a\":1", "[1,2", "{\"a\":[1,2")) {
            var threw = false
            try {
                GltfJsonParser(bad).parseRoot()
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            expect(threw).toBe(true)
        }

        // Invalid GLB magic (size >= 12 but wrong magic)
        val badGlb = ByteArray(16) { 0x41 }
        val badGlbAsset = GltfLoader().loadGlb(badGlb)
        expect(badGlbAsset.scene.children.size).toBe(0)

        // Build binary buffer for GltfLoader:
        // off 0: 3 VEC3 float positions (36 bytes)
        // off 36: 3 VEC4 UNSIGNED_INT non-normalized values (48 bytes)
        // off 84: 2 anim times float (8 bytes)
        // off 92: 2 * 3 * 3 CUBICSPLINE translation floats (72 bytes)
        // off 164: 1 MAT3 float (36 bytes)
        // off 200: 2 bytes truncated buffer for UNSIGNED_INT truncated read
        val bin = mutableListOf<Byte>()
        val pos = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f)
        pos.forEach { w11PushF32(bin, it) }
        repeat(12) { idx -> w11PushU32(bin, idx + 1) } // 3 VEC4 UNSIGNED_INT
        w11PushF32(bin, 0f); w11PushF32(bin, 1f) // 2 times
        // 2 keyframes * (inTangent(3) + value(3) + outTangent(3)) = 18 floats
        for (i in 0 until 18) w11PushF32(bin, i.toFloat())
        for (i in 0 until 9) w11PushF32(bin, if (i % 4 == 0) 1f else 0f) // MAT3
        bin.add(1); bin.add(2) // 2 truncated bytes
        val binBytes = bin.toByteArray()
        val dataUri = DataUrlCodec.encodeBytes(binBytes, "application/octet-stream")

        val gltfJson = """
            {
              "buffers": [{"uri": "$dataUri", "byteLength": ${binBytes.size}}],
              "bufferViews": [
                {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                {"buffer": 0, "byteOffset": 36, "byteLength": 48},
                {"buffer": 0, "byteOffset": 84, "byteLength": 8},
                {"buffer": 0, "byteOffset": 92, "byteLength": 72},
                {"buffer": 0, "byteOffset": 164, "byteLength": 36},
                {"buffer": 0, "byteOffset": 200, "byteLength": 2}
              ],
              "accessors": [
                {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3"},
                {"bufferView": 1, "componentType": 5125, "count": 3, "type": "VEC4", "normalized": false},
                {"bufferView": 2, "componentType": 5126, "count": 2, "type": "SCALAR"},
                {"bufferView": 3, "componentType": 5126, "count": 6, "type": "VEC3"},
                {"bufferView": 4, "componentType": 5126, "count": 1, "type": "MAT3"},
                {"bufferView": 5, "componentType": 5125, "count": 1, "type": "SCALAR"},
                {"bufferView": 0, "componentType": 9999, "count": 1, "type": "UNKNOWN", "sparse": {"count": 1}}
              ],
              "meshes": [
                {"primitives": [{"attributes": {"POSITION": 0, "COLOR_0": 1, "TEXCOORD_0": 5, "JOINTS_0": 6}}]}
              ],
              "skins": [
                {"joints": [2]}
              ],
              "nodes": [
                {"name": "EmptyGroup"},
                {"name": "SkinnedNode", "mesh": 0, "skin": 0},
                {"name": "JointNode"}
              ],
              "animations": [
                {
                  "name": "CubicAnim",
                  "samplers": [{"input": 2, "output": 3, "interpolation": "CUBICSPLINE"}],
                  "channels": [{"sampler": 0, "target": {"node": 0, "path": "translation"}}]
                }
              ]
            }
        """.trimIndent()

        val loader = GltfLoader()
        val parsedGroup = loader.parseJson(gltfJson)
        expect(parsedGroup).toBeInstanceOf(Group::class)
        val asset: GltfAsset = loader.parseAsset(gltfJson)
        expect(asset.animations.size).toBe(1)
        expect(asset.skins.size).toBe(1)
        val groupNode = asset.scene.getObjectByName("EmptyGroup")
        expect(groupNode).toBeInstanceOf(Group::class)

        // TextureLoader.loadFromBytes + http URL error callback branch
        val pngBytes = ImageLoader.encode(
            ImageBuffer(2, 2, PixelFormat.RGBA_8888),
            ImageEncodeOptions(format = ImageFormat.PNG)
        )
        var loadedFromBytes = false
        val tLoader = TextureLoader()
        val byteTex = tLoader.loadFromBytes(pngBytes) { loadedFromBytes = true }
        expect(loadedFromBytes).toBe(true)
        expect(byteTex.width).toBe(2)

        var httpErrored = false
        tLoader.load(
            "https://127.0.0.1:1/nonexistent.png",
            onLoad = { throw IllegalStateException("w11 error trigger") },
            onError = { httpErrored = true }
        )
        expect(httpErrored).toBe(true)

        // ObjLoader sanity
        val objGroup = ObjLoader().parse("v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n")
        expect(objGroup.children.size).toBe(1)
    }

    it("covers WebGLRenderer setClearColor, clear, scene.background=null, resolveGlContext, and animationLoop VK branch", timeoutMs = 15_000L) {
        val canvas = Canvas3D(backend = GpuBackendType.OPENGL_ES, acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY, width = 32, height = 32)
        val renderer = WebGLRenderer(WebGLRendererConfig(preferVulkanWhenAvailable = false), canvas)

        // Calling setClearColor with default alpha=1f and clear() with defaults
        renderer.setClearColor(Color(0.1f, 0.2f, 0.3f))
        renderer.setClearColor(0x336699)
        renderer.clear()
        renderer.clear(color = false, depth = false, stencil = false)

        // Scene with explicit background = null so else branch in render() runs
        val sceneNoBg = Scene().apply {
            background = null
            add(Mesh(BoxGeometry(), MeshBasicMaterial()))
        }
        val cam = PerspectiveCamera(60f, 1f, 0.1f, 100f).apply { position.set(0f, 0f, 5f) }
        renderer.render(sceneNoBg, cam)
        expect(renderer.info.calls >= 1).toBe(true)

        // resolveGlContext when activeGlContext == null and canvas.glContext != null
        val canvasWithCtx = Canvas3D(backend = GpuBackendType.OPENGL_ES, acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY, width = 32, height = 32)
        val r2 = WebGLRenderer(canvas = canvasWithCtx)
        r2.clear()
        r2.dispose()

        // setAnimationLoop with Vulkan context callback + resolveGlContext fallback when canvas.glContext == null
        val vkCanvas = Canvas3D(backend = GpuBackendType.VULKAN, acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY, width = 32, height = 32)
        val rVk = WebGLRenderer(WebGLRendererConfig(preferVulkanWhenAvailable = true), vkCanvas)
        var loopFrames = 0
        rVk.setAnimationLoop { _, _ -> loopFrames++ }
        vkCanvas.dispatchVBlankFrame(16.0)
        expect(loopFrames).toBe(1)
        rVk.clear()
        rVk.setAnimationLoop(null)
        rVk.dispose()
        renderer.dispose()
    }
}

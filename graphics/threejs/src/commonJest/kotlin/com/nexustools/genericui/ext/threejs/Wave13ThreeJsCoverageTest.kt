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
import com.nexustools.genericui.ext.threejs.cameras.PerspectiveCamera
import com.nexustools.genericui.ext.threejs.core.BufferAttribute
import com.nexustools.genericui.ext.threejs.core.BufferGeometry
import com.nexustools.genericui.ext.threejs.core.EventDispatcher
import com.nexustools.genericui.ext.threejs.core.Raycaster
import com.nexustools.genericui.ext.threejs.core.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.threejs.core.res.R
import com.nexustools.genericui.ext.threejs.core.res.RC
import com.nexustools.genericui.ext.threejs.core.res.Resource
import com.nexustools.genericui.ext.threejs.geometries.BoxGeometry
import com.nexustools.genericui.ext.threejs.geometries.CylinderGeometry
import com.nexustools.genericui.ext.threejs.geometries.SphereGeometry
import com.nexustools.genericui.ext.threejs.geometries.TorusGeometry
import com.nexustools.genericui.ext.threejs.loaders.GltfAsset
import com.nexustools.genericui.ext.threejs.loaders.GltfJsonParser
import com.nexustools.genericui.ext.threejs.loaders.GltfLoader
import com.nexustools.genericui.ext.threejs.loaders.ObjLoader
import com.nexustools.genericui.ext.threejs.loaders.TextureLoader
import com.nexustools.genericui.ext.threejs.materials.MeshBasicMaterial
import com.nexustools.genericui.ext.threejs.materials.ShaderMaterial
import com.nexustools.genericui.ext.threejs.math.Box2
import com.nexustools.genericui.ext.threejs.math.Box3
import com.nexustools.genericui.ext.threejs.math.Color
import com.nexustools.genericui.ext.threejs.math.Matrix4
import com.nexustools.genericui.ext.threejs.math.Ray
import com.nexustools.genericui.ext.threejs.math.Sphere
import com.nexustools.genericui.ext.threejs.math.Vector2
import com.nexustools.genericui.ext.threejs.math.Vector3
import com.nexustools.genericui.ext.threejs.objects.Bone
import com.nexustools.genericui.ext.threejs.objects.Group
import com.nexustools.genericui.ext.threejs.objects.InstancedMesh
import com.nexustools.genericui.ext.threejs.objects.Mesh
import com.nexustools.genericui.ext.threejs.objects.Skeleton
import com.nexustools.genericui.ext.threejs.objects.SkinnedMesh
import com.nexustools.genericui.ext.threejs.renderers.WebGLRenderTarget
import com.nexustools.genericui.ext.threejs.renderers.WebGLRenderer
import com.nexustools.genericui.ext.threejs.renderers.WebGLRendererConfig
import com.nexustools.genericui.ext.threejs.scenes.Scene
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun w13PushF32(dst: MutableList<Byte>, v: Float) {
    val b = v.toBits()
    dst.add((b and 0xFF).toByte())
    dst.add(((b ushr 8) and 0xFF).toByte())
    dst.add(((b ushr 16) and 0xFF).toByte())
    dst.add(((b ushr 24) and 0xFF).toByte())
}

@JestSuite
val wave13ThreeJsCoverageSuite: JestSuiteNode = jestSuite("Wave13ThreeJsCoverageTest") {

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

    it("covers generated R, RC, Resource, and GeneratedResourceRegistry for threejs", timeoutMs = 10_000L) {
        GeneratedResourceRegistry.ensureInitialized()
        GeneratedResourceRegistry.ensureInitialized()
        expect(R).toBe(Resource)

        expect(RC.drawable).toBe(Resource.drawable)
        expect(RC.string).toBe(Resource.string)
        expect(RC.color).toBe(Resource.color)
        expect(RC.dimen).toBe(Resource.dimen)
        expect(RC.integer).toBe(Resource.integer)
        expect(RC.bool).toBe(Resource.bool)
        expect(RC.raw).toBe(Resource.raw)
        expect(RC.font).toBe(Resource.font)
        expect(RC.xml).toBe(Resource.xml)
        expect(RC.style).toBe(Resource.style)

        val resId = ResourceID(
            id = 0x336a7301,
            type = ResourceType.RAW,
            name = "threejs_w13_res",
            relativePath = "gui/ext/graphics/threejs/raw/threejs_w13_res.bin",
            nativeLibraryGroupId = "genericui-ext-threejs"
        )
        expect(RC.getString(resId)).toEqual("threejs_w13_res")
        expect(RC.getString(resId, "arg")).toEqual("threejs_w13_res")
        expect(RC.getColor(resId)).toEqual(RgbaColor.BLACK)
        expect(RC.getDimen(resId)).toBe(0f)
        expect(RC.getDrawable(resId)).toBeNull()
        expect(resId.canonicalRelativePath.startsWith("gui/")).toBe(true)

        expect(Resource.getString(resId, "fmt")).toEqual("threejs_w13_res")
        expect(Resource.getColor(resId)).toEqual(RgbaColor.BLACK)
        expect(Resource.getDimenPx(resId)).toBe(0f)
        expect(Resource.getInteger(resId)).toBe(0)
        expect(Resource.getBool(resId)).toBe(false)
        expect(Resource.getUrl(resId).isNotEmpty()).toBe(true)
        expect(Resource.getBytes(resId)).toBeNull()
        expect(Resource.openReadable(resId)).toBeNull()
        expect(Resource.openStream(resId)).toBeNull()
        expect(Resource.getImageBuffer(resId)).toBeNotNull()
    }

    it("covers GltfAsset defaults, GltfJsonParser errors, GltfLoader MAT3/unknown index componentType, TextureLoader default onLoad, and ObjLoader", timeoutMs = 15_000L) {
        val defAsset = GltfAsset(Group())
        expect(defAsset.animations.isEmpty()).toBe(true)
        expect(defAsset.skins.isEmpty()).toBe(true)

        expect(runCatching { GltfJsonParser("{\"a\":1").parseRoot() }.isFailure).toBe(true)
        expect(runCatching { GltfJsonParser("[1, 2").parseRoot() }.isFailure).toBe(true)

        val bin = mutableListOf<Byte>()
        val pos = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f)
        pos.forEach { w13PushF32(bin, it) }
        repeat(9) { w13PushF32(bin, it.toFloat()) } // 9 floats = 1 MAT3
        repeat(3) { w13PushF32(bin, it.toFloat()) } // 3 floats as index buffer with componentType=5126 (FLOAT -> else -> 0 in readComponentInt)
        val binBytes = bin.toByteArray()
        val dataUri = DataUrlCodec.encodeBytes(binBytes, "application/octet-stream")

        val gltfJson = """
            {
              "buffers": [{"uri": "$dataUri", "byteLength": ${binBytes.size}}],
              "bufferViews": [
                {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                {"buffer": 0, "byteOffset": 36, "byteLength": 36},
                {"buffer": 0, "byteOffset": 72, "byteLength": 12}
              ],
              "accessors": [
                {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3"},
                {"bufferView": 1, "componentType": 5126, "count": 1, "type": "MAT3"},
                {"bufferView": 2, "componentType": 5126, "count": 3, "type": "SCALAR"}
              ],
              "meshes": [
                {"primitives": [{"attributes": {"POSITION": 0, "COLOR_0": 1}, "indices": 2}]}
              ],
              "nodes": [
                {"name": "TriNode", "mesh": 0}
              ]
            }
        """.trimIndent()
        val loaded = GltfLoader().parseAsset(gltfJson)
        expect(loaded.scene.children.size).toBe(1)

        val pngBytes = ImageLoader.encode(
            ImageBuffer(2, 2, PixelFormat.RGBA_8888),
            ImageEncodeOptions(format = ImageFormat.PNG)
        )
        val texDefaultCallback = TextureLoader().loadFromBytes(pngBytes)
        expect(texDefaultCallback.width).toBe(2)

        val objText = """
            # comment line
            
            o QuadObj
            g QuadGroup
            v 0 0 0
            v 1 0 0
            v 1 1 0
            v 0 1 0
            vt 0 0
            vt 1 0
            vt 1 1
            vn 0 0 1
            f 1/1/1 2/2/1 3/3/1 4//
        """.trimIndent()
        val objGroup = ObjLoader().parse(objText)
        expect(objGroup.children.size).toBe(1)
    }

    it("covers Object3D parent internal set, AnimationAction edge branches, math/raycaster/instanced edges, and WebGLRenderer GL SkinnedMesh + canvas.glContext", timeoutMs = 15_000L) {
        val parentNode = Group()
        val childNode = Group()
        childNode.parent = parentNode
        expect(childNode.parent).toBe(parentNode)
        childNode.parent = null
        expect(childNode.parent).toBeNull()

        // EventDispatcher remove / dispatch edge cases
        val dispatcher = EventDispatcher()
        var evtCount = 0
        val listener: (Map<String, Any?>) -> Unit = { evtCount++ }
        dispatcher.addEventListener("ping", listener)
        expect(dispatcher.hasEventListener("ping", listener)).toBe(true)
        dispatcher.dispatchEvent("ping")
        dispatcher.removeEventListener("ping", listener)
        dispatcher.removeEventListener("missing", listener)
        expect(dispatcher.hasEventListener("missing", listener)).toBe(false)
        dispatcher.dispatchEvent("ping")
        expect(evtCount).toBe(1)

        // AnimationAction edge branches: paused, disabled, timeScale=0, negative timeScale wrap, non-loop clamp, Euler rotation, scale, weight
        val root = Group().apply { name = "root" }
        val childBone = Bone().apply { name = "Arm" }
        root.add(childBone)
        val clip = AnimationClip(
            name = "EdgeClip",
            duration = 2f,
            tracks = listOf(
                KeyframeTrack("Arm.position", floatArrayOf(0f, 2f), floatArrayOf(0f, 0f, 0f, 10f, 0f, 0f)),
                KeyframeTrack("Arm.scale", floatArrayOf(0f, 2f), floatArrayOf(1f, 1f, 1f, 2f, 2f, 2f)),
                KeyframeTrack("Arm.rotation", floatArrayOf(0f, 2f), floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f)),
                KeyframeTrack("root.quaternion", floatArrayOf(0f, 2f), floatArrayOf(0f, 0f, 0f, 1f, 0f, 1f, 0f, 0f))
            )
        )
        val mixer = AnimationMixer(root)
        val action: AnimationAction = mixer.clipAction(clip)
        action.weight = 0.5f
        action.play()
        expect(action.isRunning()).toBe(true)
        action.paused = true
        expect(action.isRunning()).toBe(false)
        mixer.update(0.5f)
        action.reset()
        action.enabled = false
        expect(action.isRunning()).toBe(false)
        action.enabled = true
        action.timeScale = 0f
        expect(action.isRunning()).toBe(false)
        action.timeScale = -1f
        mixer.update(0.5f) // negative time wraps via time + duration
        expect(action.time >= 0f).toBe(true)
        action.timeScale = 1f
        action.loop = false
        mixer.update(10f) // exceeds duration, stops running
        expect(action.isRunning()).toBe(false)
        expect(action.time).toBe(2f)
        action.stop()

        // InstancedMesh out-of-bounds & null instanceColor
        val inst = InstancedMesh(BoxGeometry(), MeshBasicMaterial(), 2)
        val tmpM = Matrix4()
        inst.setMatrixAt(-1, Matrix4())
        inst.setMatrixAt(9, Matrix4())
        expect(inst.getMatrixAt(-1, tmpM).elements[0]).toBe(1f)
        expect(inst.getMatrixAt(9, tmpM).elements[0]).toBe(1f)
        expect(inst.instanceColor).toBeNull()
        inst.setColorAt(-1, Color(1f, 0f, 0f))
        inst.setColorAt(0, Color(1f, 0f, 0f))
        expect(inst.instanceColor?.get(0)).toBe(1f)

        // Geometries & BufferGeometry edge cases
        val cyl = CylinderGeometry(radialSegments = 2, heightSegments = 0)
        val sph = SphereGeometry(widthSegments = 2, heightSegments = 1)
        val tor = TorusGeometry(radialSegments = 2, tubularSegments = 2)
        expect(cyl.getAttribute("position")?.count != null).toBe(true)
        expect(sph.getAttribute("position")?.count != null).toBe(true)
        expect(tor.getAttribute("position")?.count != null).toBe(true)

        val emptyGeo = BufferGeometry()
        emptyGeo.computeBoundingBox()
        emptyGeo.computeBoundingSphere()
        emptyGeo.computeVertexNormals()
        emptyGeo.dispose()

        // Raycaster + Box2/Box3/Sphere/Ray edges
        val b2 = Box2(Vector2(0f, 0f), Vector2(2f, 2f))
        expect(b2.containsPoint(Vector2(-1f, 0f))).toBe(false)
        expect(b2.containsPoint(Vector2(1f, 3f))).toBe(false)
        val b3 = Box3(Vector3(0f, 0f, 0f), Vector3(2f, 2f, 2f))
        expect(b3.containsPoint(Vector3(-1f, 1f, 1f))).toBe(false)
        expect(Sphere(Vector3(0f, 0f, 0f), 1f).containsPoint(Vector3(5f, 0f, 0f))).toBe(false)

        val ray = Ray(Vector3(0f, 0f, 5f), Vector3(0f, 0f, -1f))
        val outPt = Vector3()
        expect(ray.intersectTriangle(Vector3(0f, 0f, 0f), Vector3(0f, 1f, 0f), Vector3(1f, 0f, 0f), backfaceCulling = true, target = outPt)).toBeNull()
        expect(ray.intersectBox(Box3(Vector3(10f, 10f, 10f), Vector3(11f, 11f, 11f)))).toBeNull()

        val hiddenMesh = Mesh(BoxGeometry(), MeshBasicMaterial()).apply { visible = false }
        val layerMesh = Mesh(BoxGeometry(), MeshBasicMaterial()).apply { layers.set(5) }
        val raycaster = Raycaster(Vector3(0f, 0f, 5f), Vector3(0f, 0f, -1f), near = 0.1f, far = 1f)
        val hitMesh = Mesh(BoxGeometry(), MeshBasicMaterial())
        expect(raycaster.intersectObjects(listOf(hiddenMesh, layerMesh, hitMesh), recursive = false).isEmpty()).toBe(true)

        // WebGLRenderTarget dispose & PerspectiveCamera updateProjectionMatrix
        val rt = WebGLRenderTarget(16, 16)
        rt.setSize(32, 32)
        rt.dispose()

        // WebGLRenderer: canvas.glContext != null + SkinnedMesh with ShaderMaterial using uBoneMatrices (without [0])
        val glCanvas = Canvas3D(backend = GpuBackendType.OPENGL_ES, acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY, width = 32, height = 32)
        glCanvas.dispatchVBlankFrame(16.0)
        val glRenderer = WebGLRenderer(WebGLRendererConfig(preferVulkanWhenAvailable = false), glCanvas)
        val skinMat = ShaderMaterial(
            vertexShader = """
                attribute vec3 position;
                attribute vec4 skinIndex;
                attribute vec4 skinWeight;
                uniform mat4 modelViewMatrix;
                uniform mat4 projectionMatrix;
                uniform mat4 uBoneMatrices;
                void main() { gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }
            """.trimIndent(),
            fragmentShader = "void main() { gl_FragColor = vec4(1.0, 0.5, 0.25, 1.0); }"
        )
        val skinGeo = BufferGeometry().apply {
            setAttribute("position", BufferAttribute(floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f), 3))
            setAttribute("skinIndex", BufferAttribute(FloatArray(12), 4))
            setAttribute("skinWeight", BufferAttribute(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f), 4))
        }
        val bone = Bone()
        val skel = Skeleton(listOf(bone))
        val skinned = SkinnedMesh(skinGeo, skinMat).apply { bind(skel) }
        val scene = Scene().apply {
            add(skinned)
            add(bone)
        }
        val cam = PerspectiveCamera(60f, 1f, 0.1f, 100f).apply { position.set(0f, 0f, 5f) }
        glRenderer.render(scene, cam)
        expect(glRenderer.info.calls >= 1).toBe(true)
        glRenderer.dispose()
    }
}

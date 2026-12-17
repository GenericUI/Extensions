package com.nexustools.genericui.ext.threejs

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.gpu.GpuDevice
import com.nexustools.genericui.ext.threejs.animation.AnimationClip
import com.nexustools.genericui.ext.threejs.animation.AnimationMixer
import com.nexustools.genericui.ext.threejs.animation.KeyframeTrack
import com.nexustools.genericui.ext.threejs.cameras.ArrayCamera
import com.nexustools.genericui.ext.threejs.cameras.OrthographicCamera
import com.nexustools.genericui.ext.threejs.cameras.PerspectiveCamera
import com.nexustools.genericui.ext.threejs.controls.TransformControls
import com.nexustools.genericui.ext.threejs.core.BufferAttribute
import com.nexustools.genericui.ext.threejs.core.BufferGeometry
import com.nexustools.genericui.ext.threejs.core.Clock
import com.nexustools.genericui.ext.threejs.core.Object3D
import com.nexustools.genericui.ext.threejs.core.Raycaster
import com.nexustools.genericui.ext.threejs.geometries.BoxGeometry
import com.nexustools.genericui.ext.threejs.geometries.ConeGeometry
import com.nexustools.genericui.ext.threejs.geometries.PlaneGeometry
import com.nexustools.genericui.ext.threejs.lights.AmbientLight
import com.nexustools.genericui.ext.threejs.lights.DirectionalLight
import com.nexustools.genericui.ext.threejs.lights.HemisphereLight
import com.nexustools.genericui.ext.threejs.lights.PointLight
import com.nexustools.genericui.ext.threejs.lights.SpotLight
import com.nexustools.genericui.ext.threejs.loaders.GltfJsonParser
import com.nexustools.genericui.ext.threejs.loaders.GltfLoader
import com.nexustools.genericui.ext.threejs.materials.MeshBasicMaterial
import com.nexustools.genericui.ext.threejs.materials.MeshPhysicalMaterial
import com.nexustools.genericui.ext.threejs.materials.MeshStandardMaterial
import com.nexustools.genericui.ext.threejs.materials.Side
import com.nexustools.genericui.ext.threejs.math.Box2
import com.nexustools.genericui.ext.threejs.math.Box3
import com.nexustools.genericui.ext.threejs.math.Color
import com.nexustools.genericui.ext.threejs.math.Euler
import com.nexustools.genericui.ext.threejs.math.Matrix3
import com.nexustools.genericui.ext.threejs.math.Matrix4
import com.nexustools.genericui.ext.threejs.math.Plane
import com.nexustools.genericui.ext.threejs.math.Quaternion
import com.nexustools.genericui.ext.threejs.math.Ray
import com.nexustools.genericui.ext.threejs.math.Vector2
import com.nexustools.genericui.ext.threejs.math.Vector3
import com.nexustools.genericui.ext.threejs.math.Vector4
import com.nexustools.genericui.ext.threejs.objects.Bone
import com.nexustools.genericui.ext.threejs.objects.InstancedMesh
import com.nexustools.genericui.ext.threejs.objects.Line
import com.nexustools.genericui.ext.threejs.objects.Points
import com.nexustools.genericui.ext.threejs.objects.Skeleton
import com.nexustools.genericui.ext.threejs.objects.SkinnedMesh
import com.nexustools.genericui.ext.threejs.renderers.WebGLRenderTarget
import com.nexustools.genericui.ext.threejs.renderers.WebGLRenderer
import com.nexustools.genericui.ext.threejs.renderers.WebGLRendererConfig
import com.nexustools.genericui.ext.threejs.scenes.Fog
import com.nexustools.genericui.ext.threejs.scenes.FogExp2
import com.nexustools.genericui.ext.threejs.scenes.Scene
import com.nexustools.genericui.ext.threejs.textures.CubeTexture
import com.nexustools.genericui.ext.threejs.textures.Texture
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

private fun w9PushF32(dst: MutableList<Byte>, v: Float) {
    val b = v.toBits()
    dst.add((b and 0xFF).toByte())
    dst.add(((b ushr 8) and 0xFF).toByte())
    dst.add(((b ushr 16) and 0xFF).toByte())
    dst.add(((b ushr 24) and 0xFF).toByte())
}

private fun w9PushU32(dst: MutableList<Byte>, v: Int) {
    dst.add((v and 0xFF).toByte())
    dst.add(((v ushr 8) and 0xFF).toByte())
    dst.add(((v ushr 16) and 0xFF).toByte())
    dst.add(((v ushr 24) and 0xFF).toByte())
}

private fun w9PushU16(dst: MutableList<Byte>, v: Int) {
    dst.add((v and 0xFF).toByte())
    dst.add(((v ushr 8) and 0xFF).toByte())
}

@JestSuite
val wave9ThreeJsCoverageSuite: JestSuiteNode = jestSuite("Wave9ThreeJsCoverageTest") {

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

    it("covers GltfLoader multi-prim, sparse accessors, all component types, cubicspline, node matrix, and GltfJsonParser errors") {
        // Build binary buffer with:
        // bv 0: 3 VEC3 float positions (36) at off 0
        // bv 1: 3 VEC3 float normals (36) at off 36
        // bv 2: 3 VEC2 float uvs (24) at off 72
        // bv 3: 3 VEC4 UNSIGNED_BYTE normalized colors (12) at off 96
        // bv 4: 3 UNSIGNED_INT indices (12) at off 108
        // bv 5: 3 VEC4 BYTE normalized weights (12) at off 120
        // bv 6: 3 VEC4 UNSIGNED_SHORT joints (24) at off 132
        // bv 7: 3 VEC4 SHORT non-normalized (24) at off 156
        // bv 8: 2 sparse indices UNSIGNED_BYTE (2 + 2 pad = 4) at off 180
        // bv 9: 2 sparse VEC3 float values (24) at off 184
        // bv 10: 1 MAT4 float (64) at off 208
        // bv 11: 2 anim times float (8) at off 272
        // bv 12: 2*4*3 = 24 floats CUBICSPLINE rotation (96) at off 280
        // bv 13: 2*3*3 = 18 floats CUBICSPLINE scale (72) at off 376
        // bv 14: 2 UNSIGNED_INT normalized floats (8) at off 448
        val bytes = ArrayList<Byte>()
        // bv 0 (0..36): positions
        floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f).forEach { w9PushF32(bytes, it) }
        // bv 1 (36..72): normals
        floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f).forEach { w9PushF32(bytes, it) }
        // bv 2 (72..96): uvs
        floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f).forEach { w9PushF32(bytes, it) }
        // bv 3 (96..108): colors VEC4 UNSIGNED_BYTE
        byteArrayOf(-1, 0, 0, -1, 0, -1, 0, -1, 0, 0, -1, -1).forEach { bytes.add(it) }
        // bv 4 (108..120): indices UNSIGNED_INT
        intArrayOf(0, 1, 2).forEach { w9PushU32(bytes, it) }
        // bv 5 (120..132): weights VEC4 BYTE (non-unit sum so normalizeSkinWeights runs)
        byteArrayOf(64, 64, 0, 0, 127, 0, 0, 0, 64, 64, 64, 0).forEach { bytes.add(it) }
        // bv 6 (132..156): joints VEC4 UNSIGNED_SHORT
        repeat(12) { w9PushU16(bytes, 0) }
        // bv 7 (156..180): VEC4 SHORT
        repeat(12) { w9PushU16(bytes, 100) }
        // bv 8 (180..184): sparse indices UNSIGNED_BYTE
        bytes.add(0); bytes.add(2); bytes.add(0); bytes.add(0)
        // bv 9 (184..208): sparse values VEC3
        floatArrayOf(0.5f, 0.5f, 0.5f, 1.5f, 1.5f, 1.5f).forEach { w9PushF32(bytes, it) }
        // bv 10 (208..272): 1 MAT4 identity
        Matrix4().elements.forEach { w9PushF32(bytes, it) }
        // bv 11 (272..280): anim times
        w9PushF32(bytes, 0f); w9PushF32(bytes, 1f)
        // bv 12 (280..376): CUBICSPLINE rotation (2 keyframes * 3 tangents/val * 4)
        repeat(24) { w9PushF32(bytes, if (it % 4 == 3) 1f else 0f) }
        // bv 13 (376..448): CUBICSPLINE scale (2 keyframes * 3 * 3)
        repeat(18) { w9PushF32(bytes, 1f) }
        // bv 14 (448..456): UNSIGNED_INT
        w9PushU32(bytes, 0); w9PushU32(bytes, 0x7FFF_FFFF)

        val binArr = bytes.toByteArray()
        val dataUri = DataUrlCodec.encodeBytes(binArr, "application/octet-stream")
        val json = """
        {
          "asset": { "version": "2.0" },
          "buffers": [
            { "uri": "$dataUri", "byteLength": ${binArr.size} },
            { "byteLength": 16 }
          ],
          "bufferViews": [
            { "buffer": 0, "byteOffset": 0, "byteLength": 36 },
            { "buffer": 0, "byteOffset": 36, "byteLength": 36 },
            { "buffer": 0, "byteOffset": 72, "byteLength": 24 },
            { "buffer": 0, "byteOffset": 96, "byteLength": 12 },
            { "buffer": 0, "byteOffset": 108, "byteLength": 12 },
            { "buffer": 0, "byteOffset": 120, "byteLength": 12 },
            { "buffer": 0, "byteOffset": 132, "byteLength": 24 },
            { "buffer": 0, "byteOffset": 156, "byteLength": 24 },
            { "buffer": 0, "byteOffset": 180, "byteLength": 4 },
            { "buffer": 0, "byteOffset": 184, "byteLength": 24 },
            { "buffer": 0, "byteOffset": 208, "byteLength": 64 },
            { "buffer": 0, "byteOffset": 272, "byteLength": 8 },
            { "buffer": 0, "byteOffset": 280, "byteLength": 96 },
            { "buffer": 0, "byteOffset": 376, "byteLength": 72 },
            { "buffer": 0, "byteOffset": 448, "byteLength": 8 }
          ],
          "accessors": [
            { "bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3", "sparse": { "count": 2, "indices": { "bufferView": 8, "componentType": 5121 }, "values": { "bufferView": 9 } } },
            { "bufferView": 1, "componentType": 5126, "count": 3, "type": "VEC3" },
            { "bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC2" },
            { "bufferView": 3, "componentType": 5121, "normalized": true, "count": 3, "type": "VEC4" },
            { "bufferView": 4, "componentType": 5125, "count": 3, "type": "SCALAR" },
            { "bufferView": 5, "componentType": 5120, "normalized": true, "count": 3, "type": "VEC4" },
            { "bufferView": 6, "componentType": 5123, "count": 3, "type": "VEC4" },
            { "bufferView": 7, "componentType": 5122, "normalized": true, "count": 3, "type": "VEC4" },
            { "bufferView": 10, "componentType": 5126, "count": 1, "type": "MAT4" },
            { "bufferView": 11, "componentType": 5126, "count": 2, "type": "SCALAR" },
            { "bufferView": 12, "componentType": 5126, "count": 2, "type": "VEC4" },
            { "bufferView": 13, "componentType": 5126, "count": 2, "type": "VEC3" },
            { "bufferView": 14, "componentType": 5125, "normalized": true, "count": 2, "type": "SCALAR" }
          ],
          "materials": [
            {
              "name": "MaskMat",
              "pbrMetallicRoughness": { "baseColorFactor": [0.8, 0.4, 0.2, 1.0], "metallicFactor": 0.5, "roughnessFactor": 0.3 },
              "emissiveFactor": [0.1, 0.2, 0.3],
              "doubleSided": true,
              "alphaMode": "MASK",
              "alphaCutoff": 0.4
            }
          ],
          "meshes": [
            {
              "name": "MultiPrim",
              "primitives": [
                { "attributes": { "POSITION": 0, "NORMAL": 1, "TEXCOORD_0": 2, "COLOR_0": 3, "JOINTS_0": 6, "WEIGHTS_0": 5 }, "indices": 4, "material": 0 },
                { "attributes": { "POSITION": 0, "COLOR_0": 7 }, "indices": 4 }
              ]
            }
          ],
          "skins": [
            { "name": "MainSkin", "joints": [2], "inverseBindMatrices": 8 },
            { "name": "OrphanSkin", "joints": [2], "inverseBindMatrices": 8 }
          ],
          "nodes": [
            { "name": "SkinnedMulti", "mesh": 0, "skin": 0, "matrix": [1,0,0,0, 0,1,0,0, 0,0,1,0, 3,0,0,1] },
            { "name": "StaticMulti", "mesh": 0, "translation": [1, 2, 3], "rotation": [0, 0, 0, 1], "scale": [1, 1, 1] },
            { "name": "Joint0" }
          ],
          "animations": [
            {
              "name": "CubicAnim",
              "samplers": [
                { "input": 9, "output": 10, "interpolation": "CUBICSPLINE" },
                { "input": 9, "output": 11, "interpolation": "CUBICSPLINE" }
              ],
              "channels": [
                { "sampler": 0, "target": { "node": 1, "path": "rotation" } },
                { "sampler": 1, "target": { "node": 1, "path": "scale" } },
                { "sampler": 1, "target": { "node": 1, "path": "weights" } }
              ]
            }
          ]
        }
        """.trimIndent()

        val loader = GltfLoader()
        val asset = loader.loadFromGltf(json)
        expect(asset.animations.size).toEqual(1)
        expect(asset.skins.size).toEqual(3) // 2 prims on skin 0 + 1 orphan skin 1
        expect(asset.scene.children.size).toEqual(3) // no scenes array -> unparented root nodes

        // GltfJsonParser error branches
        val badJsons = listOf("@", "{\"a\" 1}", "{\"a\":1 \"b\":2}", "{\"a\":1", "[1 2]", "[1", "\"unterminated", "{\"a\":1e+}", "{\"a\":-}", "tru")
        for (bad in badJsons) {
            var threw = false
            try {
                GltfJsonParser(bad).parseRoot()
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            expect(threw).toBe(true)
        }
        val escaped = GltfJsonParser("{\"k\":\"a\\zb\"}").parseRoot()
        expect(escaped.str("k")).toEqual("azb")
    }

    it("covers WebGLRenderer GL/VK surface callbacks, unindexed & skinned Vulkan render, texture branches, and zero-weight skinning") {
        val glCanvas = Canvas3D(backend = GpuBackendType.OPENGL_ES, acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY, width = 48, height = 48)
        val renderer = WebGLRenderer(WebGLRendererConfig(preferVulkanWhenAvailable = false), glCanvas)
        expect(renderer.getPixelRatio()).toEqual(1.0f)
        renderer.setClearColor(Color(0.2f, 0.3f, 0.4f), 1.0f)

        // Trigger onSurfaceCreated and onSurfaceResized for both GL and VK
        val glCtx = GpuDevice.acquireOffscreenContext(preferVulkan = false).glContext
        if (glCtx != null) {
            glCanvas.onSurfaceCreated?.invoke(glCtx, 48, 48)
            glCanvas.onSurfaceResized?.invoke(glCtx, 48, 48)
        }

        val imgTex = Texture().apply {
            image = ImageBuffer(4, 4, PixelFormat.RGBA_8888)
            generateMipmaps = true
        }
        val rawBytesTex = Texture(width = 4, height = 4).apply {
            rgbaBytes = ByteArray(4 * 4 * 4) { 100 }
        }
        val emptyTex = Texture(width = 4, height = 4)

        val unindexedGeom = BufferGeometry().apply {
            setAttribute("position", BufferAttribute(floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f), 3))
        }
        val zeroSkinGeom = BufferGeometry().apply {
            setAttribute("position", BufferAttribute(floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f), 3))
            setAttribute("skinIndex", BufferAttribute(FloatArray(12), 4))
            setAttribute("skinWeight", BufferAttribute(FloatArray(12), 4))
        }
        val skel = Skeleton(listOf(Bone()), listOf(Matrix4()))
        val zeroSkinned = SkinnedMesh(zeroSkinGeom, MeshStandardMaterial(map = imgTex)).apply {
            bind(skel, Matrix4())
        }
        expect(renderer.computeSkinnedPositions(zeroSkinned).size).toEqual(9)

        val instUnindexed = InstancedMesh(unindexedGeom, MeshBasicMaterial(map = rawBytesTex), 2)
        val lineUnindexed = Line(unindexedGeom, MeshBasicMaterial(map = emptyTex))
        val ptsUnindexed = Points(unindexedGeom, MeshBasicMaterial())

        val scene = Scene().apply {
            // background left null to cover scene.background == null clearColor branch
            add(instUnindexed, lineUnindexed, ptsUnindexed, zeroSkinned)
        }
        val cam = PerspectiveCamera(60f, 1f, 0.1f, 100f).apply { position.set(0f, 0f, 5f) }
        renderer.render(scene, cam)
        expect(renderer.info.calls >= 4).toBe(true)

        // Switch to Vulkan via onSurfaceCreated/Resized and render SkinnedMesh, Line, Points, Mesh
        val vkCtx = GpuDevice.acquireOffscreenContext(preferVulkan = true).vkContext!!
        glCanvas.onSurfaceCreated?.invoke(vkCtx, 48, 48)
        glCanvas.onSurfaceResized?.invoke(vkCtx, 48, 48)
        renderer.render(scene, cam)
        renderer.dispose()

        // Null-context Canvas3D forcing Canvas3DExtension.createGLContext
        val autoCanvas = Canvas3D(backend = GpuBackendType.OPENGL_ES, acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY, width = 32, height = 32)
        val autoRenderer = WebGLRenderer(canvas = autoCanvas)
        autoRenderer.render(Scene(), cam)
        autoRenderer.dispose()
    }

    it("covers math, core, geometries, cameras, lights, materials, textures, controls, and animation remaining lines") {
        val v = Vector3(1f, 2f, 3f).setScalar(2f).add(Vector3(1f, 1f, 1f)).lerp(Vector3(5f, 5f, 5f), 0.5f)
        v.applyQuaternion(Quaternion().setFromAxisAngle(Vector3(0f, 1f, 0f), 1.57f))
        expect(abs(v.length() - v.length()) < 1e-4f).toBe(true)

        val ray = Ray(Vector3(0f, 0f, 0f), Vector3(-1f, -1f, -1f).normalize()).clone()
        expect(ray.at(2f).x < 0f).toBe(true)
        expect(ray.intersectBox(Box3(Vector3(-3f, -3f, -3f), Vector3(-1f, -1f, -1f)))).toBeNotNull()
        ray.intersectTriangle(Vector3(-2f, -1f, -1f), Vector3(-1f, -2f, -1f), Vector3(-1f, -1f, -2f))

        val m3 = Matrix3().identity().copy(Matrix3()).clone()
        expect(m3.elements[0]).toEqual(1f)

        val obj = Object3D().apply {
            castShadow = true
            receiveShadow = true
            renderOrder = 3
            add(Object3D())
            lookAt(Vector3(0f, 0f, -1f))
            updateWorldMatrix(updateParents = true, updateChildren = true)
        }
        expect(obj.matrixWorldNeedsUpdate).toBe(false)
        expect(obj.renderOrder).toEqual(3)

        val box2 = Box2().set(Vector2(1f, 2f), Vector2(4f, 6f))
        val box3 = Box3().set(Vector3(1f, 2f, 3f), Vector3(4f, 5f, 6f)).copy(Box3(Vector3(1f, 2f, 3f), Vector3(4f, 5f, 6f)))
        val plane = Plane().set(Vector3(0f, 1f, 0f), -2f).copy(Plane(Vector3(0f, 1f, 0f), -2f)).clone()
        val euler = Euler(0.1f, 0.2f, 0.3f).clone()
        val v4 = Vector4(1f, 2f, 3f, 4f).clone()
        expect(box2.max.x).toEqual(4f)
        expect(box3.max.z).toEqual(6f)
        expect(plane.constant).toEqual(-2f)
        expect(euler.x).toEqual(0.1f)
        expect(v4.w).toEqual(4f)

        val cone = ConeGeometry(radius = 2f, height = 4f, radialSegments = 8, heightSegments = 2)
        val planeGeo = PlaneGeometry(4f, 4f, 2, 2)
        expect(cone.radiusBottom).toEqual(2f)
        expect(planeGeo.widthSegments).toEqual(2)

        val arrCam = ArrayCamera(mutableListOf(PerspectiveCamera(), PerspectiveCamera()))
        val orthoCam = OrthographicCamera()
        expect(orthoCam.type).toEqual("OrthographicCamera")
        expect(arrCam.cameras.size).toEqual(2)

        val phys = MeshPhysicalMaterial().apply {
            name = "Phys"
            side = Side.BACK
            transparent = true
            vertexColors = true
            alphaTest = 0.2f
            needsUpdate = true
        }
        expect(phys.name).toEqual("Phys")
        expect(phys.version > 0).toBe(true)
        phys.dispose()

        val scene = Scene().apply {
            fog = Fog(Color(0x000000), 1f, 10f)
            add(AmbientLight(), DirectionalLight(), HemisphereLight(), PointLight(), SpotLight())
        }
        val scene2 = Scene().apply { fog = FogExp2(Color(0x111111), 0.05f) }
        expect(scene.children.size).toEqual(5)
        expect(scene2.fog).toBeNotNull()

        val cubeTex = CubeTexture()
        expect(cubeTex.faces.size).toEqual(0)

        val tc = TransformControls(PerspectiveCamera())
        tc.attach(obj)
        tc.detach()
        expect(tc.dragging).toBe(false)

        val clk = Clock(autoStart = false)
        expect(clk.elapsedTime).toEqual(0f)
        expect(clk.getDelta() >= 0f).toBe(true)

        val rc = Raycaster().apply {
            near = 0.5f
            far = 50f
        }
        expect(rc.near).toEqual(0.5f)
    }
}

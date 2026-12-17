package com.nexustools.genericui.ext.threejs

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.threejs.animation.AnimationClip
import com.nexustools.genericui.ext.threejs.animation.AnimationMixer
import com.nexustools.genericui.ext.threejs.animation.KeyframeTrack
import com.nexustools.genericui.ext.threejs.cameras.PerspectiveCamera
import com.nexustools.genericui.ext.threejs.controls.OrbitControls
import com.nexustools.genericui.ext.threejs.controls.TransformControls
import com.nexustools.genericui.ext.threejs.core.BufferAttribute
import com.nexustools.genericui.ext.threejs.core.BufferGeometry
import com.nexustools.genericui.ext.threejs.core.Object3D
import com.nexustools.genericui.ext.threejs.geometries.BoxGeometry
import com.nexustools.genericui.ext.threejs.lights.AmbientLight
import com.nexustools.genericui.ext.threejs.lights.DirectionalLight
import com.nexustools.genericui.ext.threejs.lights.HemisphereLight
import com.nexustools.genericui.ext.threejs.lights.PointLight
import com.nexustools.genericui.ext.threejs.lights.SpotLight
import com.nexustools.genericui.ext.threejs.loaders.GltfJsonParser
import com.nexustools.genericui.ext.threejs.loaders.GltfLoader
import com.nexustools.genericui.ext.threejs.loaders.ObjLoader
import com.nexustools.genericui.ext.threejs.loaders.TextureLoader
import com.nexustools.genericui.ext.threejs.materials.BlendingMode
import com.nexustools.genericui.ext.threejs.materials.LineBasicMaterial
import com.nexustools.genericui.ext.threejs.materials.MeshBasicMaterial
import com.nexustools.genericui.ext.threejs.materials.MeshLambertMaterial
import com.nexustools.genericui.ext.threejs.materials.MeshPhongMaterial
import com.nexustools.genericui.ext.threejs.materials.MeshPhysicalMaterial
import com.nexustools.genericui.ext.threejs.materials.PointsMaterial
import com.nexustools.genericui.ext.threejs.materials.ShaderMaterial
import com.nexustools.genericui.ext.threejs.materials.Side
import com.nexustools.genericui.ext.threejs.math.Color
import com.nexustools.genericui.ext.threejs.math.Matrix4
import com.nexustools.genericui.ext.threejs.objects.InstancedMesh
import com.nexustools.genericui.ext.threejs.objects.Line
import com.nexustools.genericui.ext.threejs.objects.LineSegments
import com.nexustools.genericui.ext.threejs.objects.Mesh
import com.nexustools.genericui.ext.threejs.objects.Points
import com.nexustools.genericui.ext.threejs.objects.Sprite
import com.nexustools.genericui.ext.threejs.renderers.WebGLRenderTarget
import com.nexustools.genericui.ext.threejs.renderers.WebGLRenderer
import com.nexustools.genericui.ext.threejs.renderers.WebGLRendererConfig
import com.nexustools.genericui.ext.threejs.scenes.Fog
import com.nexustools.genericui.ext.threejs.scenes.FogExp2
import com.nexustools.genericui.ext.threejs.scenes.Scene
import com.nexustools.genericui.ext.threejs.textures.CubeTexture
import com.nexustools.genericui.ext.threejs.textures.DataTexture
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val threeJsControlsLoadersAndRendererSuite: JestSuiteNode = jestSuite("ThreeJsControlsLoadersAndRendererTest") {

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

    it("exercisesOrbitControlsAndTransformControls") {
        val cam = PerspectiveCamera(60f, 1f, 0.1f, 100f).apply {
            position.set(0f, 2f, 5f)
        }
        val canvas = Canvas3D(backend = GpuBackendType.OPENGL_ES, width = 400, height = 300)
        val orbit = OrbitControls(cam, canvas)
        var orbitChanges = 0
        orbit.addEventListener("change") { orbitChanges++ }
        orbit.autoRotate = true
        orbit.update(0.5f)
        expect(orbitChanges).toEqual(1)

        // Rotate drag
        canvas.onPointerDown?.invoke(PointerEvent(x = 100f, y = 100f, button = 0, buttonsMask = 1))
        canvas.onPointerMove?.invoke(PointerEvent(x = 140f, y = 120f, button = 0, buttonsMask = 1))
        canvas.onPointerUp?.invoke(PointerEvent(x = 140f, y = 120f))
        // Pan drag via shiftKey / right mouse button
        canvas.onPointerDown?.invoke(PointerEvent(x = 100f, y = 100f, button = 2, buttonsMask = 2))
        canvas.onPointerMove?.invoke(PointerEvent(x = 120f, y = 80f, button = 2, buttonsMask = 2))
        canvas.onPointerUp?.invoke(PointerEvent(x = 120f, y = 80f))
        // Wheel zoom
        canvas.onWheel?.invoke(WheelEvent(x = 100f, y = 100f, deltaX = 0f, deltaY = 120f))
        canvas.onWheel?.invoke(WheelEvent(x = 100f, y = 100f, deltaX = 0f, deltaY = -120f))
        expect(orbitChanges >= 5).toBe(true)

        orbit.enabled = false
        expect(orbit.update(0.1f)).toBe(false)

        // TransformControls across translate / rotate / scale modes
        val targetMesh = Mesh(BoxGeometry())
        val tcCanvas = Canvas3D(backend = GpuBackendType.OPENGL_ES, width = 400, height = 300)
        val transform = TransformControls(cam, tcCanvas)
        var objChanges = 0
        transform.addEventListener("objectChange") { objChanges++ }
        transform.attach(targetMesh)
        expect(transform.controlledObject === targetMesh).toBe(true)

        transform.mode = "translate"
        tcCanvas.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f, buttonsMask = 1))
        tcCanvas.onPointerMove?.invoke(PointerEvent(x = 60f, y = 30f, buttonsMask = 1))
        tcCanvas.onPointerUp?.invoke(PointerEvent(x = 60f, y = 30f))
        expect(targetMesh.position.x > 0f).toBe(true)

        transform.mode = "rotate"
        tcCanvas.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f, buttonsMask = 1))
        tcCanvas.onPointerMove?.invoke(PointerEvent(x = 50f, y = 20f, buttonsMask = 1))
        tcCanvas.onPointerUp?.invoke(PointerEvent(x = 50f, y = 20f))
        expect(targetMesh.rotation.y != 0f).toBe(true)

        transform.mode = "scale"
        tcCanvas.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f, buttonsMask = 1))
        tcCanvas.onPointerMove?.invoke(PointerEvent(x = 60f, y = 10f, buttonsMask = 1))
        tcCanvas.onPointerUp?.invoke(PointerEvent(x = 60f, y = 10f))
        expect(targetMesh.scale.x > 1f).toBe(true)
        expect(objChanges).toEqual(3)

        transform.detach()
        expect(transform.controlledObject).toBeNull()
        expect(transform.visible).toBe(false)
    }

    it("exercisesObjLoaderGltfJsonParserAndTextureLoader") {
        val objSource = """
            # Sample quad + tri OBJ
            o QuadMesh
            v 0 0 0
            v 1 0 0
            v 1 1 0
            v 0 1 0
            vt 0 0
            vt 1 0
            vt 1 1
            vt 0 1
            vn 0 0 1
            f 1/1/1 2/2/1 3/3/1 4/4/1
        """.trimIndent()
        val group = ObjLoader().parse(objSource)
        expect(group.children.size).toEqual(1)
        val parsedMesh = group.children[0] as Mesh
        expect(parsedMesh.name).toEqual("QuadMesh")
        expect(parsedMesh.geometry.vertexCount).toEqual(6)
        expect(parsedMesh.geometry.getAttribute("normal") != null).toBe(true)
        expect(parsedMesh.geometry.getAttribute("uv") != null).toBe(true)

        // OBJ without normals triggers computeVertexNormals()
        val minimalObj = """
            g Tri
            v 0 0 0
            v 1 0 0
            v 0 1 0
            f 1 2 3
        """.trimIndent()
        val minimalMesh = ObjLoader().parse(minimalObj).children[0] as Mesh
        expect(minimalMesh.geometry.getAttribute("normal") != null).toBe(true)

        // GltfJsonParser escapes, exponents, bools, null, malformed error
        val parsedJson = GltfJsonParser(
            """{"s":"hi\n\"\\\/\b\f\r\t\u0041","n":-1.5e2,"b":true,"f":false,"nil":null,"arr":[1,2]}"""
        ).parseRoot()
        expect(parsedJson.str("s")?.endsWith("A")).toBe(true)
        expect(parsedJson.double("n")).toEqual(-150.0)
        expect(parsedJson.bool("b")).toBe(true)
        expect(parsedJson.bool("f")).toBe(false)
        expect(parsedJson.intList("arr")).toEqual(listOf(1, 2))

        var jsonErr: IllegalArgumentException? = null
        try {
            GltfJsonParser("{bad").parseRoot()
        } catch (t: IllegalArgumentException) {
            jsonErr = t
        }
        expect(jsonErr).toBeNotNull()

        val emptyGlbGroup = GltfLoader().parseGlb(byteArrayOf(0, 1, 2, 3))
        expect(emptyGlbGroup.children.isEmpty()).toBe(true)

        var gltfErr: IllegalArgumentException? = null
        try {
            GltfLoader().parseJson("{bad")
        } catch (t: IllegalArgumentException) {
            gltfErr = t
        }
        expect(gltfErr).toBeNotNull()

        // TextureLoader
        val texLoader = TextureLoader()
        val rawBuf = ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(4 * 4 * 4) { (-1).toByte() })
        val texFromBuf = texLoader.fromImageBuffer(rawBuf)
        expect(texFromBuf.width).toEqual(4)
        expect(texFromBuf.height).toEqual(4)

        val pngBytes = ImageLoader.encode(rawBuf, ImageEncodeOptions(ImageFormat.PNG))
        var loadedCb = false
        val texFromBytes = texLoader.loadFromBytes(pngBytes) { loadedCb = true }
        expect(loadedCb).toBe(true)
        expect(texFromBytes.width).toEqual(4)

        val fallbackMissing = texLoader.load("/nonexistent/path/missing.png")
        expect(fallbackMissing.width).toEqual(64)
        expect(fallbackMissing.height).toEqual(64)

        var errCb: Throwable? = null
        val prevHook = ImageLoader.platformDecoderHook
        try {
            ImageLoader.platformDecoderHook = { _, _ ->
                throw IllegalStateException("Simulated texture load error")
            }
            texLoader.load("/nonexistent/path/missing-err.png", onError = { errCb = it })
        } finally {
            ImageLoader.platformDecoderHook = prevHook
        }
        expect(errCb).toBeNotNull()
    }

    it("exercisesMaterialsObjectsLightsFogRenderTargetAndWebGLRendererGLAndVulkan") {
        val tex = DataTexture(ByteArray(4 * 4 * 4) { (-1).toByte() }, 4, 4)
        val cube = CubeTexture(listOf(tex))
        expect(cube.flipY).toBe(false)

        val fog = Fog(Color(0x112233), 5f, 50f).clone()
        val fogExp = FogExp2(Color(0x445566), 0.01f).clone()
        expect(fog.near).toEqual(5f)
        expect(fogExp.density).toEqual(0.01f)

        val lambert = MeshLambertMaterial(color = Color(0xff0000), map = tex)
        val phong = MeshPhongMaterial(color = Color(0x00ff00), map = tex)
        val phys = MeshPhysicalMaterial(color = Color(0x0000ff), clearcoat = 0.8f, transmission = 0.5f)
        val lineMat = LineBasicMaterial(color = Color(0xffff00))
        val ptsMat = PointsMaterial(color = Color(0x00ffff), size = 3f)
        val shaderMat = ShaderMaterial()
        val basicMat = MeshBasicMaterial(color = Color(0xffffff), map = tex, wireframe = false).apply {
            side = Side.DOUBLE
            blending = BlendingMode.ADDITIVE
            depthWrite = false
        }
        expect(lambert.type).toEqual("MeshLambertMaterial")
        expect(phong.type).toEqual("MeshPhongMaterial")
        expect(phys.type).toEqual("MeshPhysicalMaterial")
        expect(shaderMat.type).toEqual("ShaderMaterial")
        basicMat.dispose()

        val sprite = Sprite(basicMat)
        expect(sprite.type).toEqual("Sprite")

        val instMesh = InstancedMesh(BoxGeometry(), basicMat, count = 2).apply {
            setMatrixAt(1, Matrix4().makeTranslation(2f, 0f, 0f))
            setColorAt(1, Color(0xff0000))
        }
        expect(instMesh.getMatrixAt(1).elements[12]).toEqual(2f)
        expect(instMesh.getMatrixAt(99).elements[0]).toEqual(1f)

        val lineGeom = BufferGeometry().apply {
            setAttribute("position", BufferAttribute(floatArrayOf(0f, 0f, 0f, 1f, 1f, 0f, 2f, 0f, 0f, 3f, 1f, 0f), 3))
        }
        val line = Line(lineGeom, lineMat)
        val lineSegs = LineSegments(lineGeom, lineMat)
        val points = Points(lineGeom, ptsMat)

        val scene = Scene().apply {
            background = Color(0x102030)
            this.fog = fog
            add(
                AmbientLight(Color(0xffffff), 0.3f),
                DirectionalLight(Color(0xffffff), 0.8f),
                HemisphereLight(Color(0x88ccff), Color(0x442200), 0.5f),
                PointLight(Color(0xffaa00), 1f),
                SpotLight(Color(0xffffff), 1f),
                Mesh(BoxGeometry(), shaderMat),
                Mesh(BoxGeometry(), phong.apply { side = Side.BACK }),
                instMesh,
                line,
                lineSegs,
                points
            )
        }

        val camera = PerspectiveCamera(60f, 1f, 0.1f, 100f).apply {
            position.set(0f, 0f, 6f)
            lookAt(0f, 0f, 0f)
        }

        // OpenGL ES WebGLRenderer + WebGLRenderTarget
        val glCanvas = Canvas3D(backend = GpuBackendType.OPENGL_ES, acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY, width = 64, height = 64)
        val glRenderer = WebGLRenderer(WebGLRendererConfig(preferVulkanWhenAvailable = false), glCanvas)
        glRenderer.setClearColor(0x223344, 1f)
        glRenderer.setPixelRatio(1.0f)
        glRenderer.setViewport(0, 0, 64, 64)

        val rt = WebGLRenderTarget(32, 32)
        rt.setSize(48, 48)
        glRenderer.setRenderTarget(rt)
        glRenderer.render(scene, camera)
        expect(glRenderer.info.calls >= 5).toBe(true)
        glRenderer.setRenderTarget(null)
        glRenderer.render(scene, camera)
        expect(glRenderer.info.programsCount >= 1).toBe(true)
        rt.dispose()

        var animTicks = 0
        glRenderer.setAnimationLoop { _, _ -> animTicks++ }
        glCanvas.dispatchVBlankFrame(16.0)
        expect(animTicks).toEqual(1)
        glRenderer.setAnimationLoop(null)
        glRenderer.dispose()

        // Vulkan WebGLRenderer path
        val vkCanvas = Canvas3D(backend = GpuBackendType.VULKAN, acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY, width = 64, height = 64)
        val vkRenderer = WebGLRenderer(WebGLRendererConfig(preferVulkanWhenAvailable = true), vkCanvas)
        vkRenderer.render(scene, camera)
        expect(vkRenderer.info.calls >= 4).toBe(true)
        vkRenderer.dispose()

        // Non-looping AnimationAction completion + scale & rotation tracks
        val animTarget = Object3D().apply { name = "Mover" }
        val clip = AnimationClip(
            name = "MoveScaleRot",
            duration = 1f,
            tracks = listOf(
                KeyframeTrack("Mover.scale", floatArrayOf(0f, 1f), floatArrayOf(1f, 1f, 1f, 3f, 3f, 3f)),
                KeyframeTrack("Mover.rotation", floatArrayOf(0f, 1f), floatArrayOf(0f, 0f, 0f, 0f, 1f, 0f))
            )
        )
        val mixer = AnimationMixer(animTarget)
        val action = mixer.clipAction(clip)
        action.loop = false
        action.play()
        mixer.update(1.5f)
        expect(action.isRunning()).toBe(false)
        expect(abs(animTarget.scale.x - 3f) < 1e-4f).toBe(true)
        action.reset().stop()
        expect(action.time).toEqual(0f)
    }
}

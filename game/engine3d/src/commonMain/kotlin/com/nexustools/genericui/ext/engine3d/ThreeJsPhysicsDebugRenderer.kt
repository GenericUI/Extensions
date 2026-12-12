package com.nexustools.genericui.ext.engine3d

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.ext.box3d.BoxShape3D
import com.nexustools.genericui.ext.box3d.CapsuleShape3D
import com.nexustools.genericui.ext.box3d.Collider3D
import com.nexustools.genericui.ext.box3d.CylinderShape3D
import com.nexustools.genericui.ext.box3d.PhysicsDebugDraw3D
import com.nexustools.genericui.ext.box3d.SphereShape3D
import com.nexustools.genericui.ext.box3d.Transform3D
import com.nexustools.genericui.ext.box3d.Vec3
import com.nexustools.genericui.ext.box3d.World3D
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.threejs.cameras.Camera
import com.nexustools.genericui.ext.threejs.core.BufferAttribute
import com.nexustools.genericui.ext.threejs.core.BufferGeometry
import com.nexustools.genericui.ext.threejs.geometries.BoxGeometry
import com.nexustools.genericui.ext.threejs.geometries.CylinderGeometry
import com.nexustools.genericui.ext.threejs.geometries.SphereGeometry
import com.nexustools.genericui.ext.threejs.materials.LineBasicMaterial
import com.nexustools.genericui.ext.threejs.materials.MeshBasicMaterial
import com.nexustools.genericui.ext.threejs.math.Color
import com.nexustools.genericui.ext.threejs.objects.Group
import com.nexustools.genericui.ext.threejs.objects.LineSegments
import com.nexustools.genericui.ext.threejs.objects.Mesh
import com.nexustools.genericui.ext.threejs.renderers.WebGLRenderer
import com.nexustools.genericui.ext.threejs.scenes.Scene
import com.nexustools.genericui.style.color.RgbaColor

/**
 * Three.js implementation of [PhysicsDebugDraw3D] bridging `:extensions:physics:box3d` ([World3D])
 * with `:extensions:graphics:threejs` ([Scene], [Group], [WebGLRenderer]) and
 * `:extensions:graphics:canvas3d` ([Canvas3D]).
 *
 * Generates and updates wireframe meshes for 3D colliders, AABBs, joints, and contact normals.
 */
class ThreeJsPhysicsDebugRenderer(
    val world: World3D,
    val scene: Scene
) : PhysicsDebugDraw3D {
    val debugGroup: Group = Group().apply { name = "Box3DDebugGroup" }

    override var showColliders: Boolean = true
    override var showAABBs: Boolean = false
    override var showJoints: Boolean = true
    override var showContacts: Boolean = true

    private val colliderMeshes = mutableMapOf<Collider3D, Mesh>()
    private val activeCollidersThisPass = mutableSetOf<Collider3D>()
    private val linePositionsThisPass = mutableListOf<Float>()
    private var overlayLineSegments: LineSegments? = null

    private val dynamicMaterial = MeshBasicMaterial(color = Color(0x4ade80), wireframe = true)
    private val staticMaterial = MeshBasicMaterial(color = Color(0x60a5fa), wireframe = true)
    private val sleepingMaterial = MeshBasicMaterial(color = Color(0x94a3b8), wireframe = true)
    private val overlayLineMaterial = LineBasicMaterial(color = Color(0xfacc15), linewidth = 1.5f)

    init {
        scene.add(debugGroup)
    }

    /**
     * Synchronizes debug wireframe meshes and line segments in [debugGroup] with the current state of [world].
     */
    fun update() {
        renderWorld(world)
    }

    override fun beginDebugFrame() {
        activeCollidersThisPass.clear()
        linePositionsThisPass.clear()
        overlayLineSegments?.let { debugGroup.remove(it) }
        overlayLineSegments = null
    }

    override fun endDebugFrame() {
        val iter = colliderMeshes.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.key !in activeCollidersThisPass) {
                debugGroup.remove(entry.value)
                iter.remove()
            }
        }
        if (linePositionsThisPass.isNotEmpty()) {
            val geom = BufferGeometry()
            geom.setAttribute("position", BufferAttribute(linePositionsThisPass.toFloatArray(), 3))
            val lines = LineSegments(geom, overlayLineMaterial)
            overlayLineSegments = lines
            debugGroup.add(lines)
        }
    }

    override fun drawColliderShape(collider: Collider3D, worldTransform: Transform3D, color: RgbaColor) {
        activeCollidersThisPass.add(collider)
        val mesh = colliderMeshes.getOrPut(collider) {
            val created = createColliderWireframeMesh(collider)
            debugGroup.add(created)
            created
        }
        mesh.position.set(worldTransform.position.x, worldTransform.position.y, worldTransform.position.z)
        mesh.quaternion.set(
            worldTransform.rotation.x,
            worldTransform.rotation.y,
            worldTransform.rotation.z,
            worldTransform.rotation.w
        )
        mesh.material = when (color) {
            staticBodyColor -> staticMaterial
            sleepingBodyColor -> sleepingMaterial
            else -> dynamicMaterial
        }
    }

    override fun drawLine(start: Vec3, end: Vec3, color: RgbaColor) {
        linePositionsThisPass.add(start.x)
        linePositionsThisPass.add(start.y)
        linePositionsThisPass.add(start.z)
        linePositionsThisPass.add(end.x)
        linePositionsThisPass.add(end.y)
        linePositionsThisPass.add(end.z)
    }

    /**
     * Starts an automatic VBlank simulation and rendering loop on [renderer] (backed by [Canvas3D]),
     * stepping [world], updating debug wireframes, and rendering [scene] from [camera] on every frame.
     */
    fun startSimulationLoop(
        renderer: WebGLRenderer,
        camera: Camera
    ) {
        val onFrameStep = createFrameStepCallback(world) {
            renderer.render(scene, camera)
        }
        renderer.setAnimationLoop { deltaMs, _ ->
            onFrameStep((deltaMs / 1000.0).toFloat())
        }
    }

    /**
     * Convenience helper creating a [WebGLRenderer] bound to [canvas] and running the physics + debug render loop.
     */
    fun bindToCanvas3D(
        camera: Camera,
        canvas: Canvas3D = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED
        )
    ): WebGLRenderer {
        val renderer = WebGLRenderer(canvas = canvas)
        startSimulationLoop(renderer, camera)
        return renderer
    }

    private fun createColliderWireframeMesh(collider: Collider3D): Mesh {
        val geometry: BufferGeometry = when (val s = collider.shape) {
            is BoxShape3D -> BoxGeometry(
                s.halfExtents.x * 2f,
                s.halfExtents.y * 2f,
                s.halfExtents.z * 2f
            )
            is SphereShape3D -> SphereGeometry(s.radius, 12, 8)
            is CapsuleShape3D -> CylinderGeometry(s.radius, s.radius, (s.halfHeight + s.radius) * 2f, 12, 1)
            is CylinderShape3D -> CylinderGeometry(s.radius, s.radius, s.halfHeight * 2f, 12, 1)
            else -> {
                val aabb = s.computeAABB(Transform3D())
                val ext = aabb.extents
                BoxGeometry(ext.x * 2f, ext.y * 2f, ext.z * 2f)
            }
        }
        return Mesh(geometry, dynamicMaterial)
    }
}

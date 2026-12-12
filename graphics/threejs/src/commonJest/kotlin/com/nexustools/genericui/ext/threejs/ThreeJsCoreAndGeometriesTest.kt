package com.nexustools.genericui.ext.threejs

import com.nexustools.genericui.ext.threejs.cameras.ArrayCamera
import com.nexustools.genericui.ext.threejs.cameras.Camera
import com.nexustools.genericui.ext.threejs.cameras.OrthographicCamera
import com.nexustools.genericui.ext.threejs.cameras.PerspectiveCamera
import com.nexustools.genericui.ext.threejs.core.BufferAttribute
import com.nexustools.genericui.ext.threejs.core.BufferGeometry
import com.nexustools.genericui.ext.threejs.core.Clock
import com.nexustools.genericui.ext.threejs.core.EventDispatcher
import com.nexustools.genericui.ext.threejs.core.Layers
import com.nexustools.genericui.ext.threejs.core.Object3D
import com.nexustools.genericui.ext.threejs.core.Raycaster
import com.nexustools.genericui.ext.threejs.geometries.BoxGeometry
import com.nexustools.genericui.ext.threejs.geometries.ConeGeometry
import com.nexustools.genericui.ext.threejs.geometries.CylinderGeometry
import com.nexustools.genericui.ext.threejs.geometries.PlaneGeometry
import com.nexustools.genericui.ext.threejs.geometries.SphereGeometry
import com.nexustools.genericui.ext.threejs.geometries.TorusGeometry
import com.nexustools.genericui.ext.threejs.materials.MeshBasicMaterial
import com.nexustools.genericui.ext.threejs.math.Matrix4
import com.nexustools.genericui.ext.threejs.math.Vector2
import com.nexustools.genericui.ext.threejs.math.Vector3
import com.nexustools.genericui.ext.threejs.math.Vector4
import com.nexustools.genericui.ext.threejs.objects.Group
import com.nexustools.genericui.ext.threejs.objects.Mesh
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.PI
import kotlin.math.abs

@JestSuite
val threeJsCoreAndGeometriesSuite: JestSuiteNode = jestSuite("ThreeJsCoreAndGeometriesTest") {

    it("exercisesEventDispatcherLayersClockAndBufferAttribute") {
        val dispatcher = EventDispatcher()
        var eventCount = 0
        val listener: (Map<String, Any?>) -> Unit = { eventCount++ }
        dispatcher.addEventListener("ping", listener)
        dispatcher.addEventListener("ping", listener) // deduplicated
        expect(dispatcher.hasEventListener("ping", listener)).toBe(true)
        dispatcher.dispatchEvent("ping", mapOf("value" to 42))
        expect(eventCount).toEqual(1)
        dispatcher.removeEventListener("ping", listener)
        expect(dispatcher.hasEventListener("ping", listener)).toBe(false)
        dispatcher.dispatchEvent("ping")
        expect(eventCount).toEqual(1)

        val l1 = Layers()
        val l2 = Layers()
        l1.enable(3)
        l2.set(3)
        expect(l1.isEnabled(3)).toBe(true)
        expect(l1.test(l2)).toBe(true)
        l1.toggle(3)
        expect(l1.isEnabled(3)).toBe(false)
        l1.enableAll()
        expect(l1.isEnabled(15)).toBe(true)
        l1.disable(15)
        expect(l1.isEnabled(15)).toBe(false)
        l1.disableAll()
        expect(l1.test(l2)).toBe(false)

        val clock = Clock(autoStart = true)
        expect(clock.getDelta()).toEqual(0f) // auto-starts
        expect(clock.running).toBe(true)
        expect(clock.getElapsedTime() >= 0f).toBe(true)
        clock.stop()
        expect(clock.running).toBe(false)

        val attr = BufferAttribute(FloatArray(8), 4, normalized = true)
        expect(attr.count).toEqual(2)
        attr.setXY(0, 1f, 2f).setXYZ(0, 3f, 4f, 5f).setXYZW(1, 6f, 7f, 8f, 9f)
        expect(attr.getVector2(0)).toEqual(Vector2(3f, 4f))
        expect(attr.getVector3(0)).toEqual(Vector3(3f, 4f, 5f))
        expect(attr.getVector4(1)).toEqual(Vector4(6f, 7f, 8f, 9f))
        val prevVer = attr.version
        attr.needsUpdate = true
        expect(attr.version).toEqual(prevVer + 1)
        expect(attr.clone().getW(1)).toEqual(9f)
    }

    it("exercisesBufferGeometryObject3DHierarchyAndAllGeometries") {
        // Non-indexed and indexed normal/bounds computation
        val triGeom = BufferGeometry().apply {
            setAttribute("position", BufferAttribute(floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f), 3))
        }
        expect(triGeom.vertexCount).toEqual(3)
        triGeom.computeVertexNormals()
        val nAttr = triGeom.getAttribute("normal")!!
        expect(abs(nAttr.getZ(0) - 1f) < 1e-4f).toBe(true)
        triGeom.applyMatrix4(Matrix4().makeTranslation(0f, 0f, 2f))
        expect(triGeom.boundingBox?.min?.z).toEqual(2f)
        triGeom.deleteAttribute("normal")
        expect(triGeom.getAttribute("normal")).toBeNull()
        var disposed = false
        triGeom.addEventListener("dispose") { disposed = true }
        triGeom.dispose()
        expect(disposed).toBe(true)

        // All 6 built-in procedural geometries
        val box = BoxGeometry(2f, 4f, 6f)
        val plane = PlaneGeometry(4f, 2f, 2, 2)
        val sphere = SphereGeometry(2f, 12, 8)
        val cylinder = CylinderGeometry(1f, 2f, 4f, 12, 2)
        val cone = ConeGeometry(1.5f, 3f, 12, 1)
        val torus = TorusGeometry(2f, 0.5f, 8, 12)
        expect(box.type).toEqual("BoxGeometry")
        expect(plane.type).toEqual("PlaneGeometry")
        expect(sphere.type).toEqual("SphereGeometry")
        expect(cylinder.type).toEqual("CylinderGeometry")
        expect(cone.type).toEqual("ConeGeometry")
        expect(torus.type).toEqual("TorusGeometry")
        expect(box.vertexCount).toEqual(24)
        expect(plane.vertexCount).toEqual(9)
        expect(sphere.vertexCount > 50).toBe(true)
        expect(cylinder.vertexCount > 20).toBe(true)
        expect(cone.vertexCount > 10).toBe(true)
        expect(torus.vertexCount > 50).toBe(true)

        // Object3D hierarchy, world transforms, traverseVisible
        val group = Group().apply { name = "rootGroup" }
        val child = Mesh(box, MeshBasicMaterial()).apply { name = "boxMesh" }
        val hiddenChild = Mesh(plane, MeshBasicMaterial()).apply {
            name = "hiddenPlane"
            visible = false
        }
        group.add(child, hiddenChild)
        group.add(group) // self-add ignored
        group.translateX(5f).translateY(2f).translateZ(-1f)
        child.translateX(3f).rotateX(0.1f).rotateY(0.2f).rotateZ(0.3f)
        expect(group.getObjectByName("boxMesh") === child).toBe(true)
        expect(group.getObjectByName("missing")).toBeNull()

        val worldPos = child.getWorldPosition()
        expect(abs(worldPos.x - 8f) < 1e-4f).toBe(true)

        val allTraversed = mutableListOf<String>()
        val visibleTraversed = mutableListOf<String>()
        group.traverse { allTraversed.add(it.name) }
        group.traverseVisible { visibleTraversed.add(it.name) }
        expect(allTraversed.size).toEqual(3)
        expect(visibleTraversed.size).toEqual(2)

        group.remove(hiddenChild)
        expect(group.children.size).toEqual(1)
        group.clear()
        expect(group.children.isEmpty()).toBe(true)
    }

    it("exercisesRaycasterWithPerspectiveOrthographicAndBaseCameras") {
        val perspCam = PerspectiveCamera(60f, 1f, 0.1f, 100f).apply {
            position.set(0f, 0f, 10f)
            lookAt(0f, 0f, 0f)
            updateMatrixWorld()
        }
        val orthoCam = OrthographicCamera(-5f, 5f, 5f, -5f, 0.1f, 100f).apply {
            position.set(0f, 0f, 10f)
            zoom = 2f
            updateProjectionMatrix()
            updateMatrixWorld()
        }
        val arrayCam = ArrayCamera(mutableListOf(perspCam))
        expect(arrayCam.type).toEqual("ArrayCamera")
        val baseCam = Camera().apply {
            position.set(0f, 0f, 10f)
            updateMatrixWorld()
        }

        val indexedBox = Mesh(BoxGeometry(2f, 2f, 2f), MeshBasicMaterial())
        val unindexedTri = Mesh(
            BufferGeometry().apply {
                setAttribute("position", BufferAttribute(floatArrayOf(-1f, -1f, -4f, 1f, -1f, -4f, 0f, 1f, -4f), 3))
            },
            MeshBasicMaterial()
        )
        val group = Group().apply { add(indexedBox, unindexedTri) }
        group.updateMatrixWorld(true)

        val raycaster = Raycaster()
        raycaster.setFromCamera(Vector2(0f, 0f), perspCam)
        val hitsPersp = raycaster.intersectObject(group, recursive = true)
        expect(hitsPersp.size >= 2).toBe(true)
        expect(hitsPersp.first().object3D === indexedBox).toBe(true)

        // Non-recursive on group finds nothing
        expect(raycaster.intersectObject(group, recursive = false).isEmpty()).toBe(true)

        // Orthographic & base Camera picking + intersectObjects
        raycaster.setFromCamera(Vector2(0f, 0f), orthoCam)
        expect(raycaster.intersectObjects(listOf(indexedBox, unindexedTri)).isNotEmpty()).toBe(true)
        raycaster.setFromCamera(Vector2(0f, 0f), baseCam)
        expect(raycaster.intersectObject(indexedBox).isNotEmpty()).toBe(true)

        // Layer mismatch & near/far clipping
        indexedBox.layers.set(4)
        expect(raycaster.intersectObject(indexedBox).isEmpty()).toBe(true)
        indexedBox.layers.set(0)
        raycaster.near = 20f
        expect(raycaster.intersectObject(indexedBox).isEmpty()).toBe(true)
    }
}

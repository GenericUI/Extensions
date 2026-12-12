package com.nexustools.genericui.ext.engine3d

import com.nexustools.genericui.component.media.AbstractCanvas
import com.nexustools.genericui.ext.engine.scene.EntityBehavior
import com.nexustools.genericui.ext.engine.scene.SceneEntity
import com.nexustools.genericui.ext.threejs.cameras.PerspectiveCamera
import com.nexustools.genericui.ext.threejs.controls.OrbitControls
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Interactive spherical orbit camera module wrapping Three.js [PerspectiveCamera] and [OrbitControls].
 */
class OrbitCamera3DModule(
    val camera: PerspectiveCamera = PerspectiveCamera(50f, 800f / 600f, 0.1f, 2000f),
    canvas: AbstractCanvas<*>? = null
) : EntityBehavior() {

    val controls: OrbitControls = OrbitControls(camera = camera, canvas = canvas)

    fun attachToCanvas(canvas: AbstractCanvas<*>) {
        controls.attachToCanvas(canvas)
    }

    override fun onAttach(owner: SceneEntity) {
        val dx = owner.transform.position.x - controls.target.x
        val dy = owner.transform.position.y - controls.target.y
        val dz = owner.transform.position.z - controls.target.z
        val desiredRadius = sqrt(dx * dx + dy * dy + dz * dz)
        if (desiredRadius > controls.minDistance) {
            controls.update(0f)
            val curDx = camera.position.x - controls.target.x
            val curDy = camera.position.y - controls.target.y
            val curDz = camera.position.z - controls.target.z
            val curRadius = sqrt(curDx * curDx + curDy * curDy + curDz * curDz).coerceAtLeast(controls.minDistance)
            val curTheta = atan2(curDx, curDz)
            val curPhi = acos((curDy / curRadius).coerceIn(-1f, 1f))

            val desiredTheta = atan2(dx, dz)
            val desiredPhi = acos((dy / desiredRadius).coerceIn(-1f, 1f))
            controls.dolly(desiredRadius / curRadius)
            controls.rotateLeft(curTheta - desiredTheta)
            controls.rotateUp(curPhi - desiredPhi)
        } else {
            camera.position.set(
                owner.transform.position.x,
                owner.transform.position.y,
                owner.transform.position.z
            )
        }
        controls.update(0f)
        owner.scene?.getSubsystem<SceneGraph3DSubsystem>()?.attachObject(camera)
    }

    override fun onTick(deltaSeconds: Float) {
        controls.update(deltaSeconds)
        entity?.transform?.position?.set(camera.position.x, camera.position.y, camera.position.z)
    }
}

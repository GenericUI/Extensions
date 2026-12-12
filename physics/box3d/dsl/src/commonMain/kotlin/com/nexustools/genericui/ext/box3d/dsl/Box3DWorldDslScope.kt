package com.nexustools.genericui.ext.box3d.dsl

import com.nexustools.genericui.ext.box3d.BodyType3D
import com.nexustools.genericui.ext.box3d.PhysicsDebugDraw3D
import com.nexustools.genericui.ext.box3d.RigidBody3D
import com.nexustools.genericui.ext.box3d.RigidBodyDesc3D
import com.nexustools.genericui.ext.box3d.Vec3
import com.nexustools.genericui.ext.box3d.World3D
import com.nexustools.genericui.ext.dsl.GenericUiDslMarker

/**
 * Fluent DSL scope for populating a 3D physics [World3D] and optionally configuring a [PhysicsDebugDraw3D].
 */
@GenericUiDslMarker
class Box3DWorldDslScope(
    val world: World3D = World3D(),
    var debugRenderer: PhysicsDebugDraw3D? = null
) {
    /**
     * Creates a [RigidBody3D] in [world] and configures its colliders via [Box3DRigidBodyDslScope].
     */
    fun rigidBody(
        type: BodyType3D = BodyType3D.DYNAMIC,
        x: Float = 0f,
        y: Float = 0f,
        z: Float = 0f,
        onTransformUpdated: ((RigidBody3D) -> Unit)? = null,
        block: (Box3DRigidBodyDslScope.() -> Unit)? = null
    ): RigidBody3D {
        val created = world.createRigidBody(
            desc = RigidBodyDesc3D(type = type, position = Vec3(x, y, z)),
            onTransformUpdated = onTransformUpdated
        )
        if (block != null) {
            Box3DRigidBodyDslScope(created).block()
        }
        return created
    }

    /**
     * Creates a dynamic [RigidBody3D] in [world].
     */
    fun dynamicRigidBody(
        x: Float = 0f,
        y: Float = 0f,
        z: Float = 0f,
        onTransformUpdated: ((RigidBody3D) -> Unit)? = null,
        block: (Box3DRigidBodyDslScope.() -> Unit)? = null
    ): RigidBody3D = rigidBody(
        type = BodyType3D.DYNAMIC,
        x = x,
        y = y,
        z = z,
        onTransformUpdated = onTransformUpdated,
        block = block
    )

    /**
     * Creates a static [RigidBody3D] in [world].
     */
    fun staticRigidBody(
        x: Float = 0f,
        y: Float = 0f,
        z: Float = 0f,
        onTransformUpdated: ((RigidBody3D) -> Unit)? = null,
        block: (Box3DRigidBodyDslScope.() -> Unit)? = null
    ): RigidBody3D = rigidBody(
        type = BodyType3D.STATIC,
        x = x,
        y = y,
        z = z,
        onTransformUpdated = onTransformUpdated,
        block = block
    )

    /**
     * Creates a kinematic [RigidBody3D] in [world].
     */
    fun kinematicRigidBody(
        x: Float = 0f,
        y: Float = 0f,
        z: Float = 0f,
        onTransformUpdated: ((RigidBody3D) -> Unit)? = null,
        block: (Box3DRigidBodyDslScope.() -> Unit)? = null
    ): RigidBody3D = rigidBody(
        type = BodyType3D.KINEMATIC,
        x = x,
        y = y,
        z = z,
        onTransformUpdated = onTransformUpdated,
        block = block
    )
}

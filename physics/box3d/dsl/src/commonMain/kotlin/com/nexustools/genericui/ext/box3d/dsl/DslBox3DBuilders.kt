package com.nexustools.genericui.ext.box3d.dsl

import com.nexustools.genericui.ext.box3d.Vec3
import com.nexustools.genericui.ext.box3d.World3D
import com.nexustools.genericui.ext.dsl.GenericUiDslMarker

/**
 * Standalone [World3D] DSL builder.
 */
fun world3D(
    gravity: Vec3 = Vec3(0f, -9.81f, 0f),
    block: (@GenericUiDslMarker Box3DWorldDslScope.() -> Unit)? = null
): World3D {
    val world = World3D(gravity = gravity)
    if (block != null) {
        Box3DWorldDslScope(world = world).block()
    }
    return world
}

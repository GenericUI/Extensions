package com.nexustools.genericui.ext.box2d.dsl

import com.nexustools.genericui.ext.box2d.Vec2
import com.nexustools.genericui.ext.box2d.World2D
import com.nexustools.genericui.ext.dsl.GenericUiDslMarker

/**
 * Standalone [World2D] DSL builder.
 */
fun world2D(
    gravity: Vec2 = Vec2(0f, -9.81f),
    allowSleeping: Boolean = true,
    block: (@GenericUiDslMarker Box2DWorldDslScope.() -> Unit)? = null
): World2D {
    val world = World2D(gravity = gravity, allowSleeping = allowSleeping)
    if (block != null) {
        Box2DWorldDslScope(world = world).block()
    }
    return world
}

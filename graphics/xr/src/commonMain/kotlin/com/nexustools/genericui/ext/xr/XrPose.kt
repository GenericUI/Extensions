package com.nexustools.genericui.ext.xr

/**
 * Spatial pose within an [XrReferenceSpace] (`XRPose`).
 */
open class XrPose(
    val transform: XrRigidTransform,
    val emulatedPosition: Boolean = false,
    val linearVelocity: XrPoint? = null,
    val angularVelocity: XrPoint? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is XrPose) return false
        return transform == other.transform &&
            emulatedPosition == other.emulatedPosition &&
            linearVelocity == other.linearVelocity &&
            angularVelocity == other.angularVelocity
    }

    override fun hashCode(): Int {
        var result = transform.hashCode()
        result = 31 * result + emulatedPosition.hashCode()
        result = 31 * result + (linearVelocity?.hashCode() ?: 0)
        result = 31 * result + (angularVelocity?.hashCode() ?: 0)
        return result
    }
}

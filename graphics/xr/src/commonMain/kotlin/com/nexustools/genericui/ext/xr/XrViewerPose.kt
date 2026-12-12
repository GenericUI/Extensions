package com.nexustools.genericui.ext.xr

/**
 * Viewer head pose and per-eye [views] (`XRViewerPose`).
 */
class XrViewerPose(
    transform: XrRigidTransform,
    val views: List<XrView>,
    emulatedPosition: Boolean = false,
    linearVelocity: XrPoint? = null,
    angularVelocity: XrPoint? = null
) : XrPose(
    transform = transform,
    emulatedPosition = emulatedPosition,
    linearVelocity = linearVelocity,
    angularVelocity = angularVelocity
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is XrViewerPose) return false
        if (!super.equals(other)) return false
        return views == other.views
    }

    override fun hashCode(): Int {
        var result = super.hashCode()
        result = 31 * result + views.hashCode()
        return result
    }
}

package com.nexustools.genericui.ext.xr

/**
 * Coordinate reference space (`XRReferenceSpace` / `XRBoundedReferenceSpace`).
 */
data class XrReferenceSpace(
    val type: XrReferenceSpaceType,
    val originOffset: XrRigidTransform = XrRigidTransform.IDENTITY,
    val boundsGeometry: List<XrPoint> = emptyList()
) {
    /**
     * Returns a derived reference space transformed by [additionalOffset].
     */
    fun getOffsetReferenceSpace(additionalOffset: XrRigidTransform): XrReferenceSpace =
        copy(originOffset = originOffset.multiply(additionalOffset))
}

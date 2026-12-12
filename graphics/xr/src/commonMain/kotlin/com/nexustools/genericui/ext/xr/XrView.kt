package com.nexustools.genericui.ext.xr

import kotlin.math.tan

/**
 * Per-eye view projection and pose transform (`XRView`).
 */
class XrView(
    val eye: XrEye,
    projectionMatrix: FloatArray,
    val transform: XrRigidTransform = XrRigidTransform.IDENTITY,
    val recommendedViewportScale: Double? = null
) {
    private val storedProjection: FloatArray = projectionMatrix.copyOf()

    init {
        require(storedProjection.size == 16) { "XRView projectionMatrix must have 16 elements." }
    }

    val projectionMatrix: FloatArray
        get() = storedProjection.copyOf()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is XrView) return false
        return eye == other.eye &&
            storedProjection.contentEquals(other.storedProjection) &&
            transform == other.transform &&
            recommendedViewportScale == other.recommendedViewportScale
    }

    override fun hashCode(): Int {
        var result = eye.hashCode()
        result = 31 * result + storedProjection.contentHashCode()
        result = 31 * result + transform.hashCode()
        result = 31 * result + (recommendedViewportScale?.hashCode() ?: 0)
        return result
    }

    companion object {
        /**
         * Builds a right-handed OpenGL/WebGL column-major symmetric perspective projection matrix.
         */
        fun symmetricPerspectiveMatrix(
            fovYRad: Double,
            aspect: Double,
            near: Double,
            far: Double
        ): FloatArray {
            val safeNear = near.coerceAtLeast(1e-4)
            val safeAspect = aspect.coerceAtLeast(1e-4)
            val f = 1.0 / tan((fovYRad.coerceIn(0.05, 3.05)) * 0.5)
            val m10: Double
            val m14: Double
            if (far.isInfinite() || far <= safeNear) {
                m10 = -1.0
                m14 = -2.0 * safeNear
            } else {
                val nf = 1.0 / (safeNear - far)
                m10 = (far + safeNear) * nf
                m14 = 2.0 * far * safeNear * nf
            }
            return floatArrayOf(
                (f / safeAspect).toFloat(), 0f, 0f, 0f,
                0f, f.toFloat(), 0f, 0f,
                0f, 0f, m10.toFloat(), -1f,
                0f, 0f, m14.toFloat(), 0f
            )
        }

        /**
         * Builds a right-handed OpenGL/WebGL column-major asymmetric frustum projection matrix
         * from signed OpenXR half-angles (in radians).
         */
        fun asymmetricPerspectiveMatrix(
            angleLeftRad: Double,
            angleRightRad: Double,
            angleDownRad: Double,
            angleUpRad: Double,
            near: Double,
            far: Double
        ): FloatArray {
            val safeNear = near.coerceAtLeast(1e-4)
            val tanLeft = tan(angleLeftRad)
            val tanRight = tan(angleRightRad)
            val tanDown = tan(angleDownRad)
            val tanUp = tan(angleUpRad)
            val tanWidth = tanRight - tanLeft
            val tanHeight = tanUp - tanDown
            val a = (tanRight + tanLeft) / tanWidth
            val b = (tanUp + tanDown) / tanHeight
            val m10: Double
            val m14: Double
            if (far.isInfinite() || far <= safeNear) {
                m10 = -1.0
                m14 = -2.0 * safeNear
            } else {
                val nf = 1.0 / (safeNear - far)
                m10 = (far + safeNear) * nf
                m14 = 2.0 * far * safeNear * nf
            }
            return floatArrayOf(
                (2.0 / tanWidth).toFloat(), 0f, 0f, 0f,
                0f, (2.0 / tanHeight).toFloat(), 0f, 0f,
                a.toFloat(), b.toFloat(), m10.toFloat(), -1f,
                0f, 0f, m14.toFloat(), 0f
            )
        }
    }
}

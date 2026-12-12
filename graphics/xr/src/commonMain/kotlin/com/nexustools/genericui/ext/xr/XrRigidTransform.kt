package com.nexustools.genericui.ext.xr

import kotlin.math.sqrt

/**
 * WebXR `XRRigidTransform` pairing a 3D [position] (`w = 1.0`) and normalized [orientation]
 * quaternion, producing a column-major 4x4 transformation [matrix] and rigid [inverse].
 */
class XrRigidTransform(
    position: XrPoint = XrPoint(0.0, 0.0, 0.0, 1.0),
    orientation: XrQuaternion = XrQuaternion.IDENTITY
) {
    val position: XrPoint = XrPoint(position.x, position.y, position.z, 1.0)
    val orientation: XrQuaternion = orientation.normalized()

    private val cachedMatrix: FloatArray = computeMatrix(this.position, this.orientation)

    /**
     * Column-major 4x4 transformation matrix (`FloatArray(16)`). Returns a fresh copy so
     * callers cannot mutate internal transform state.
     */
    val matrix: FloatArray
        get() = cachedMatrix.copyOf()

    /**
     * Returns the rigid inverse transform `T^-1` such that `this.multiply(inverse())` and
     * `inverse().multiply(this)` yield the identity transform.
     */
    fun inverse(): XrRigidTransform {
        val qInv = orientation.conjugate()
        val rotatedNegPos = qInv.rotateVector(-position.x, -position.y, -position.z)
        return XrRigidTransform(rotatedNegPos, qInv)
    }

    /**
     * Returns the composition `this * other`.
     */
    fun multiply(other: XrRigidTransform): XrRigidTransform {
        val combinedPos = transformPoint(other.position)
        val combinedOri = orientation.multiply(other.orientation)
        return XrRigidTransform(combinedPos, combinedOri)
    }

    /**
     * Applies this rigid transform to [point], preserving `point.w` scaling for translation.
     */
    fun transformPoint(point: XrPoint): XrPoint {
        val rotated = orientation.rotateVector(point.x, point.y, point.z)
        return XrPoint(
            x = rotated.x + position.x * point.w,
            y = rotated.y + position.y * point.w,
            z = rotated.z + position.z * point.w,
            w = point.w
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is XrRigidTransform) return false
        return position == other.position && orientation == other.orientation
    }

    override fun hashCode(): Int {
        var result = position.hashCode()
        result = 31 * result + orientation.hashCode()
        return result
    }

    override fun toString(): String = "XrRigidTransform(position=$position, orientation=$orientation)"

    companion object {
        val IDENTITY: XrRigidTransform = XrRigidTransform()

        /**
         * Extracts an [XrRigidTransform] from a 16-element column-major 4x4 rigid matrix.
         */
        fun fromMatrix(m: FloatArray): XrRigidTransform {
            require(m.size >= 16) { "Rigid transform matrix must have 16 elements." }
            val m00 = m[0].toDouble()
            val m10 = m[1].toDouble()
            val m20 = m[2].toDouble()
            val m01 = m[4].toDouble()
            val m11 = m[5].toDouble()
            val m21 = m[6].toDouble()
            val m02 = m[8].toDouble()
            val m12 = m[9].toDouble()
            val m22 = m[10].toDouble()

            val trace = m00 + m11 + m22
            val quat = when {
                trace > 0.0 -> {
                    val s = sqrt(trace + 1.0) * 2.0
                    XrQuaternion(
                        x = (m21 - m12) / s,
                        y = (m02 - m20) / s,
                        z = (m10 - m01) / s,
                        w = 0.25 * s
                    )
                }
                m00 > m11 && m00 > m22 -> {
                    val s = sqrt(1.0 + m00 - m11 - m22) * 2.0
                    XrQuaternion(
                        x = 0.25 * s,
                        y = (m01 + m10) / s,
                        z = (m02 + m20) / s,
                        w = (m21 - m12) / s
                    )
                }
                m11 > m22 -> {
                    val s = sqrt(1.0 + m11 - m00 - m22) * 2.0
                    XrQuaternion(
                        x = (m01 + m10) / s,
                        y = 0.25 * s,
                        z = (m12 + m21) / s,
                        w = (m02 - m20) / s
                    )
                }
                else -> {
                    val s = sqrt(1.0 + m22 - m00 - m11) * 2.0
                    XrQuaternion(
                        x = (m02 + m20) / s,
                        y = (m12 + m21) / s,
                        z = 0.25 * s,
                        w = (m10 - m01) / s
                    )
                }
            }
            return XrRigidTransform(
                position = XrPoint(m[12].toDouble(), m[13].toDouble(), m[14].toDouble(), 1.0),
                orientation = quat
            )
        }

        private fun computeMatrix(p: XrPoint, q: XrQuaternion): FloatArray {
            val xx = q.x * q.x
            val yy = q.y * q.y
            val zz = q.z * q.z
            val xy = q.x * q.y
            val xz = q.x * q.z
            val yz = q.y * q.z
            val wx = q.w * q.x
            val wy = q.w * q.y
            val wz = q.w * q.z
            return floatArrayOf(
                (1.0 - 2.0 * (yy + zz)).toFloat(),
                (2.0 * (xy + wz)).toFloat(),
                (2.0 * (xz - wy)).toFloat(),
                0f,
                (2.0 * (xy - wz)).toFloat(),
                (1.0 - 2.0 * (xx + zz)).toFloat(),
                (2.0 * (yz + wx)).toFloat(),
                0f,
                (2.0 * (xz + wy)).toFloat(),
                (2.0 * (yz - wx)).toFloat(),
                (1.0 - 2.0 * (xx + yy)).toFloat(),
                0f,
                p.x.toFloat(),
                p.y.toFloat(),
                p.z.toFloat(),
                1f
            )
        }
    }
}

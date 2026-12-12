package com.nexustools.genericui.ext.xr

import kotlin.math.sqrt

/**
 * Quaternion representing 3D orientation (`x`, `y`, `z`, `w`).
 */
data class XrQuaternion(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val z: Double = 0.0,
    val w: Double = 1.0
) {
    /**
     * Returns a unit-length quaternion, falling back to [IDENTITY] when the norm is zero or non-finite.
     */
    fun normalized(): XrQuaternion {
        val lenSq = x * x + y * y + z * z + w * w
        if (!lenSq.isFinite() || lenSq <= 1e-24) return IDENTITY
        val invLen = 1.0 / sqrt(lenSq)
        return XrQuaternion(x * invLen, y * invLen, z * invLen, w * invLen)
    }

    /**
     * Returns the conjugate `(-x, -y, -z, w)` (which equals the inverse for unit quaternions).
     */
    fun conjugate(): XrQuaternion = XrQuaternion(-x, -y, -z, w)

    /**
     * Returns the Hamilton product `this * other`, normalized to unit length.
     */
    fun multiply(other: XrQuaternion): XrQuaternion = XrQuaternion(
        x = w * other.x + x * other.w + y * other.z - z * other.y,
        y = w * other.y - x * other.z + y * other.w + z * other.x,
        z = w * other.z + x * other.y - y * other.x + z * other.w,
        w = w * other.w - x * other.x - y * other.y - z * other.z
    ).normalized()

    /**
     * Rotates the 3D vector `(vx, vy, vz)` by this quaternion (assuming unit length).
     */
    fun rotateVector(vx: Double, vy: Double, vz: Double): XrPoint {
        val q = normalized()
        val tx = 2.0 * (q.y * vz - q.z * vy)
        val ty = 2.0 * (q.z * vx - q.x * vz)
        val tz = 2.0 * (q.x * vy - q.y * vx)
        val rx = vx + q.w * tx + (q.y * tz - q.z * ty)
        val ry = vy + q.w * ty + (q.z * tx - q.x * tz)
        val rz = vz + q.w * tz + (q.x * ty - q.y * tx)
        return XrPoint(rx, ry, rz, 1.0)
    }

    companion object {
        val IDENTITY: XrQuaternion = XrQuaternion(0.0, 0.0, 0.0, 1.0)
    }
}

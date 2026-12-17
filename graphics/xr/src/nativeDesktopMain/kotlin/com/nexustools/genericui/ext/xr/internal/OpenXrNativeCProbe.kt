@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.xr.internal

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.value

/**
 * Shared 64-bit OpenXR 1.0 C-ABI probe (`xrCreateInstance`, `xrGetSystem`, `xrDestroyInstance`)
 * over dynamically resolved loader symbols.
 */
internal object OpenXrNativeCProbe {
    data class ProbeResult(
        val instanceCreated: Boolean,
        val systemAvailable: Boolean,
        val createResultCode: Int,
        val systemResultCode: Int
    )

    private const val XR_TYPE_INSTANCE_CREATE_INFO: Int = 3
    private const val XR_TYPE_SYSTEM_GET_INFO: Int = 4
    private const val XR_FORM_FACTOR_HEAD_MOUNTED_DISPLAY: Int = 1
    private const val XR_API_VERSION_1_0: Long = 1L shl 48

    private const val SIZE_INSTANCE_CREATE_INFO: Int = 328
    private const val SIZE_SYSTEM_GET_INFO: Int = 24

    fun probeHmdSystem(resolveSymbol: (String) -> COpaquePointer?): ProbeResult {
        val fnCreate = resolveSymbol("xrCreateInstance")
            ?.reinterpret<CFunction<(COpaquePointer?, CPointer<LongVar>?) -> Int>>()
            ?: return ProbeResult(false, false, -1, -1)
        val fnGetSystem = resolveSymbol("xrGetSystem")
            ?.reinterpret<CFunction<(Long, COpaquePointer?, CPointer<LongVar>?) -> Int>>()
            ?: return ProbeResult(false, false, -1, -1)
        val fnDestroy = resolveSymbol("xrDestroyInstance")
            ?.reinterpret<CFunction<(Long) -> Int>>()
            ?: return ProbeResult(false, false, -1, -1)

        return memScoped {
            val createInfo = allocArray<ByteVar>(SIZE_INSTANCE_CREATE_INFO)
            for (i in 0 until SIZE_INSTANCE_CREATE_INFO) {
                createInfo[i] = 0
            }
            writeInt(createInfo, 0, XR_TYPE_INSTANCE_CREATE_INFO)
            writeAscii(createInfo, 24, "GenericUI", 128)
            writeInt(createInfo, 152, 1)
            writeAscii(createInfo, 156, "GenericUI-XR", 128)
            writeInt(createInfo, 284, 1)
            writeLong(createInfo, 288, XR_API_VERSION_1_0)

            val instanceVar = alloc<LongVar>()
            instanceVar.value = 0L
            val createRes = fnCreate.invoke(createInfo, instanceVar.ptr)
            val instance = instanceVar.value
            if (createRes < 0 || instance == 0L) {
                return@memScoped ProbeResult(
                    instanceCreated = false,
                    systemAvailable = false,
                    createResultCode = createRes,
                    systemResultCode = -1
                )
            }

            try {
                val sysInfo = allocArray<ByteVar>(SIZE_SYSTEM_GET_INFO)
                for (i in 0 until SIZE_SYSTEM_GET_INFO) {
                    sysInfo[i] = 0
                }
                writeInt(sysInfo, 0, XR_TYPE_SYSTEM_GET_INFO)
                writeInt(sysInfo, 16, XR_FORM_FACTOR_HEAD_MOUNTED_DISPLAY)

                val sysIdVar = alloc<LongVar>()
                sysIdVar.value = 0L
                val sysRes = fnGetSystem.invoke(instance, sysInfo, sysIdVar.ptr)
                ProbeResult(
                    instanceCreated = true,
                    systemAvailable = sysRes >= 0 && sysIdVar.value != 0L,
                    createResultCode = createRes,
                    systemResultCode = sysRes
                )
            } finally {
                fnDestroy.invoke(instance)
            }
        }
    }

    private fun writeInt(base: CPointer<ByteVar>, offset: Int, value: Int) {
        val ptr = checkNotNull(base + offset) { "Null native pointer at offset $offset" }
        ptr.reinterpret<IntVar>().pointed.value = value
    }

    private fun writeLong(base: CPointer<ByteVar>, offset: Int, value: Long) {
        val ptr = checkNotNull(base + offset) { "Null native pointer at offset $offset" }
        ptr.reinterpret<LongVar>().pointed.value = value
    }

    private fun writeAscii(base: CPointer<ByteVar>, offset: Int, text: String, maxLen: Int) {
        val limit = minOf(text.length, maxLen - 1)
        for (i in 0 until limit) {
            base[offset + i] = text[i].code.toByte()
        }
        base[offset + limit] = 0
    }
}

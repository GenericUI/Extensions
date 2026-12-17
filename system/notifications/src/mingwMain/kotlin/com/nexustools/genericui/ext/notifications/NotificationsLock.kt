@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.notifications

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.windows.CRITICAL_SECTION
import platform.windows.DeleteCriticalSection
import platform.windows.EnterCriticalSection
import platform.windows.InitializeCriticalSection
import platform.windows.LeaveCriticalSection
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.createCleaner

private class Win32CriticalSectionResource(
    val cs: CPointer<CRITICAL_SECTION>
)

private fun allocateWin32CriticalSection(): CPointer<CRITICAL_SECTION> {
    val cs = nativeHeap.alloc<CRITICAL_SECTION>()
    InitializeCriticalSection(cs.ptr)
    return cs.ptr
}

internal actual class NotificationsLock actual constructor() {
    private val resource = Win32CriticalSectionResource(allocateWin32CriticalSection())

    @OptIn(ExperimentalNativeApi::class)
    @Suppress("unused")
    private val cleaner = createCleaner(resource) { res ->
        DeleteCriticalSection(res.cs)
        nativeHeap.free(res.cs)
    }

    actual fun lock() {
        EnterCriticalSection(resource.cs)
    }

    actual fun unlock() {
        LeaveCriticalSection(resource.cs)
    }
}

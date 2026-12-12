package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.system.PermissionStatus

/**
 * Platform-specific media capture provider contract for device enumeration, runtime permission
 * queries, audio/video capture (`getUserMedia`), and display capture (`getDisplayMedia`).
 */
interface MediaCaptureProvider {
    val backendId: String
    val isSupported: Boolean
    val supportsDisplayCapture: Boolean

    fun enumerateDevices(): List<MediaDeviceDescriptor>

    fun checkAudioPermission(): PermissionStatus = PermissionStatus.PROMPT_REQUIRED

    fun checkVideoPermission(): PermissionStatus = PermissionStatus.PROMPT_REQUIRED

    suspend fun requestUserMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack>

    suspend fun requestDisplayMedia(constraints: MediaCaptureConstraints): List<CapturedMediaTrack>

    fun addDeviceChangeListener(listener: () -> Unit): Disposable

    fun dispose()
}

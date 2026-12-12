package com.nexustools.genericui.ext.capture

/**
 * Constraints passed to [MediaCaptureManager.getUserMedia] and [MediaCaptureManager.getDisplayMedia].
 */
data class MediaCaptureConstraints(
    val audioEnabled: Boolean = false,
    val videoEnabled: Boolean = false,
    val displayMedia: Boolean = false,
    val audioDeviceId: String? = null,
    val audioDeviceIdExact: Boolean = false,
    val videoDeviceId: String? = null,
    val videoDeviceIdExact: Boolean = false,
    val sampleRate: Int? = null,
    val channelCount: Int? = null,
    val echoCancellation: Boolean? = null,
    val noiseSuppression: Boolean? = null,
    val autoGainControl: Boolean? = null,
    val width: Int? = null,
    val height: Int? = null,
    val minWidth: Int? = null,
    val maxWidth: Int? = null,
    val minHeight: Int? = null,
    val maxHeight: Int? = null,
    val frameRate: Double? = null,
    val facingMode: String? = null,
    val facingModeExact: Boolean = false,
    val displaySurface: String? = null,
    val systemAudio: Boolean = false
)

package com.nexustools.genericui.ext.capture

/**
 * Describes a physical or host-enumerated audio/video input or audio output device.
 */
data class MediaDeviceDescriptor(
    val deviceId: String,
    val kind: MediaDeviceKind,
    val label: String,
    val groupId: String = "",
    val isDefault: Boolean = false,
    val supportedSampleRates: List<Int> = if (kind == MediaDeviceKind.VIDEO_INPUT) emptyList() else listOf(44100, 48000),
    val maxChannelCount: Int = if (kind == MediaDeviceKind.VIDEO_INPUT) 0 else 2,
    val supportedWidths: List<Int> = if (kind == MediaDeviceKind.VIDEO_INPUT) listOf(640, 1280, 1920) else emptyList(),
    val supportedHeights: List<Int> = if (kind == MediaDeviceKind.VIDEO_INPUT) listOf(480, 720, 1080) else emptyList(),
    val maxFrameRate: Double = if (kind == MediaDeviceKind.VIDEO_INPUT) 30.0 else 0.0,
    val facingMode: String? = null
)

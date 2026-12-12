package com.nexustools.genericui.ext.capture

/**
 * Configuration options for [MediaRecordingSession] and [MediaCaptureManager.createRecorder].
 */
data class MediaRecordingOptions(
    val mimeType: String = "",
    val audioBitsPerSecond: Int = 128_000,
    val videoBitsPerSecond: Int = 2_500_000,
    val bitsPerSecond: Int? = null,
    val timesliceMs: Long? = null
)

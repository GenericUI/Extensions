package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.Disposable

/**
 * Extension coordinator for `:extensions:media:capture`, exposing capability probes, the shared
 * [MediaCaptureManager], and convenience helpers for enumerating devices and capturing streams.
 */
object MediaCaptureExtension {
    val isSupported: Boolean
        get() = MediaCaptureManager.shared.isSupported

    val supportsDisplayCapture: Boolean
        get() = MediaCaptureManager.shared.supportsDisplayCapture

    fun manager(): MediaCaptureManager = MediaCaptureManager.shared

    fun install(providerOverride: MediaCaptureProvider? = null) {
        if (providerOverride != null) {
            MediaCaptureManager.shared.setProviderOverride(providerOverride)
        } else {
            MediaCaptureManager.shared.currentProvider()
        }
    }

    fun enumerateDevices(): List<MediaDeviceDescriptor> =
        MediaCaptureManager.shared.enumerateDevices()

    suspend fun getUserMedia(
        constraints: MediaCaptureConstraints = MediaCaptureConstraints(audioEnabled = true)
    ): List<CapturedMediaTrack> = MediaCaptureManager.shared.getUserMedia(constraints)

    suspend fun getDisplayMedia(
        constraints: MediaCaptureConstraints = MediaCaptureConstraints(videoEnabled = true, displayMedia = true)
    ): List<CapturedMediaTrack> = MediaCaptureManager.shared.getDisplayMedia(constraints)

    fun createRecorder(
        tracks: List<CapturedMediaTrack>,
        options: MediaRecordingOptions = MediaRecordingOptions()
    ): MediaRecordingSession = MediaCaptureManager.shared.createRecorder(tracks, options)

    fun addDeviceChangeListener(listener: () -> Unit): Disposable =
        MediaCaptureManager.shared.addDeviceChangeListener(listener)

    fun resetForTesting() {
        MediaCaptureManager.shared.reset()
    }
}

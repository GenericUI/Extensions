package com.nexustools.genericui.ext.capture

/**
 * Browser (`js` / `wasmJs`) JS-interop bridge for `navigator.mediaDevices`.
 */
internal expect object WebMediaCaptureInterop {
    fun isMediaDevicesSupported(): Boolean
    fun isDisplayMediaSupported(): Boolean
    fun enumerateCachedDevicesEncoded(): String
    fun refreshDevices(onComplete: (encoded: String) -> Unit)
    fun requestUserMedia(
        audio: Boolean,
        video: Boolean,
        audioDeviceId: String,
        videoDeviceId: String,
        width: Int,
        height: Int,
        frameRate: Double,
        facingMode: String,
        sampleRate: Int,
        channelCount: Int,
        onSuccess: (tracksEncoded: String) -> Unit,
        onError: (errorName: String, message: String) -> Unit
    )
    fun requestDisplayMedia(
        video: Boolean,
        audio: Boolean,
        width: Int,
        height: Int,
        frameRate: Double,
        onSuccess: (tracksEncoded: String) -> Unit,
        onError: (errorName: String, message: String) -> Unit
    )
    fun stopTrack(trackId: String)
    fun setTrackEnabled(trackId: String, enabled: Boolean)
    fun startAudioCapturePipeline(
        trackId: String,
        sampleRate: Int,
        channelCount: Int,
        onPcm16Frame: (sampleRate: Int, channelCount: Int, samples: ShortArray) -> Unit
    )
    fun installDeviceChangeListener(onChanged: () -> Unit)
}

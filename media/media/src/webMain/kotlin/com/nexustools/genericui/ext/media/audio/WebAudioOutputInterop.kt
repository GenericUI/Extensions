package com.nexustools.genericui.ext.media.audio

internal expect object WebAudioOutputInterop {
    fun isAudioWorkletOutputSupported(): Boolean

    fun startStream(
        streamId: Int,
        sampleRate: Int,
        channels: Int,
        workletCapacityFrames: Int,
        onNeedData: () -> Unit,
        onStats: (consumedFrames: Int, totalWorkletUnderruns: Int) -> Unit,
        onError: (message: String) -> Unit
    )

    fun postFloatPcm(streamId: Int, samples: FloatArray, sampleCount: Int): Boolean

    fun stopStream(streamId: Int)

    fun resumeAudioContext(streamId: Int?)
}

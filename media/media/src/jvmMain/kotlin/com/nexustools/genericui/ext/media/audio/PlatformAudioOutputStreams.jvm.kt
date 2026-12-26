package com.nexustools.genericui.ext.media.audio

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

internal actual fun createPlatformAudioOutputStream(config: AudioOutputConfig): AudioOutputStream {
    if (!JvmAudioOutputStream.isFormatSupported(config)) {
        throw UnsupportedBackendCapabilityException(
            capability = "audio.output",
            backendName = "JVM",
            message = "No JVM SourceDataLine supports ${config.sampleRate}Hz/${config.channels}ch PCM."
        )
    }
    return JvmAudioOutputStream(config)
}

internal actual fun isPlatformAudioOutputSupported(): Boolean =
    JvmAudioOutputStream.isFormatSupported(AudioOutputConfig())

internal actual fun resumePlatformAudioOutputFromUserGesture(stream: AudioOutputStream?) = Unit
